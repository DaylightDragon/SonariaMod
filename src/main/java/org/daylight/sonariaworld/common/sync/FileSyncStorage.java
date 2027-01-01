package org.daylight.sonariaworld.common.sync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Default zero-setup local backend: a directory with per-record JSON envelopes, opaque base64
 * payloads, atomic writes, last-good backups, conflict archive and a metadata file holding the
 * replica UUID and last used sequence counter. No external process or database is required.
 */
public final class FileSyncStorage implements SyncStorage {
    private static final System.Logger LOG = System.getLogger("sonariaworld.sync");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final AtomicLong NONCE = new AtomicLong();

    private final Path root;
    private final Path recordsDir;
    private final Path backupsDir;
    private final Path conflictsDir;
    private final Path corruptDir;
    private final Path metaPath;
    private final Path lockPath;
    private final FileChannel lockChannel;
    private final FileLock lock;
    private final ReplicaId replicaId;
    private long lastSequence;
    private boolean closed;

    public FileSyncStorage(Path root) throws IOException {
        this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
        this.recordsDir = this.root.resolve("records");
        this.backupsDir = this.root.resolve("backups");
        this.conflictsDir = this.root.resolve("conflicts");
        this.corruptDir = this.root.resolve("corrupt");
        this.metaPath = this.root.resolve("meta.json");
        this.lockPath = this.root.resolve("store.lock");

        Files.createDirectories(recordsDir);
        Files.createDirectories(backupsDir);
        Files.createDirectories(conflictsDir);
        Files.createDirectories(corruptDir);

        FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock acquired;
        try {
            acquired = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            channel.close();
            throw new IOException("Sync store is already open in this JVM: " + this.root, e);
        } catch (IOException e) {
            channel.close();
            throw e;
        }
        if (acquired == null) {
            channel.close();
            throw new IOException("Sync store is already open: " + this.root);
        }
        this.lockChannel = channel;
        this.lock = acquired;
        try {
            Meta meta = Files.exists(metaPath) ? readMeta() : null;
            if (meta == null) {
                this.replicaId = ReplicaId.generate();
                this.lastSequence = 0L;
                writeMeta();
            } else {
                this.replicaId = meta.replicaId();
                this.lastSequence = meta.lastSequence();
            }
            long maxOwn = 0L;
            for (SyncRecord record : readAllRecords().values()) {
                maxOwn = Math.max(maxOwn, record.version().get(this.replicaId));
            }
            if (maxOwn > this.lastSequence) {
                this.lastSequence = maxOwn;
                writeMeta();
            }
        } catch (IOException | RuntimeException e) {
            try {
                acquired.release();
            } catch (IOException ignored) {
            }
            try {
                channel.close();
            } catch (IOException ignored) {
            }
            if (e instanceof IOException io) {
                throw io;
            }
            throw new IOException("Failed to open sync store: " + this.root, e);
        }
    }

    @Override
    public ReplicaId replicaId() {
        return replicaId;
    }

    @Override
    public synchronized Map<RecordKey, SyncRecord> loadAll() throws IOException {
        ensureOpen();
        return readAllRecords();
    }

    @Override
    public synchronized Optional<SyncRecord> load(RecordKey key) throws IOException {
        ensureOpen();
        Objects.requireNonNull(key, "key");
        Path file = recordPath(key);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            SyncRecord record = SyncEnvelopeJson.decode(Files.readString(file, StandardCharsets.UTF_8));
            if (!record.key().equals(key) || !record.matchesHash() || record.version().isEmpty()) {
                quarantine(file, new IOException("Invalid record for requested key"));
                return Optional.empty();
            }
            return Optional.of(record);
        } catch (IOException e) {
            quarantine(file, e);
            return Optional.empty();
        }
    }

    @Override
    public synchronized void save(SyncRecord record) throws IOException {
        ensureOpen();
        Objects.requireNonNull(record, "record");
        Path target = recordPath(record.key());
        writeAtomically(target, SyncEnvelopeJson.encode(record));
    }

    @Override
    public synchronized void remove(RecordKey key) throws IOException {
        ensureOpen();
        Files.deleteIfExists(recordPath(Objects.requireNonNull(key, "key")));
    }

    @Override
    public synchronized long nextSequence() {
        ensureOpenUnchecked();
        if (lastSequence == Long.MAX_VALUE) {
            throw new IllegalStateException("Replica sequence exhausted");
        }
        return ++lastSequence;
    }

    @Override
    public synchronized void flush() throws IOException {
        if (closed) {
            return;
        }
        writeMeta();
    }

    @Override
    public synchronized void backup(SyncRecord record, String reason) throws IOException {
        ensureOpen();
        Objects.requireNonNull(record, "record");
        String safeReason = sanitizeReason(reason);
        Path dir = backupsDir.resolve(recordPathHash(record.key()).substring(0, 2));
        Files.createDirectories(dir);
        Path target = dir.resolve(timestampToken() + "-" + safeReason + ".json");
        writeAtomically(target, SyncEnvelopeJson.encode(record));
    }

    @Override
    public synchronized void saveConflict(SyncRecord local, SyncRecord remote) throws IOException {
        ensureOpen();
        Objects.requireNonNull(local, "local");
        Objects.requireNonNull(remote, "remote");
        Path target = conflictsDir.resolve(
            timestampToken() + "-" + recordPathHash(local.key()).substring(0, 16) + ".json"
        );
        writeAtomically(target, SyncEnvelopeJson.encodeConflict(local, remote));
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) {
            return;
        }
        IOException failure = null;
        try {
            writeMeta();
        } catch (IOException e) {
            failure = e;
        }
        try {
            if (lock.isValid()) {
                lock.release();
            }
        } catch (IOException e) {
            if (failure == null) {
                failure = e;
            } else {
                failure.addSuppressed(e);
            }
        }
        try {
            lockChannel.close();
        } catch (IOException e) {
            if (failure == null) {
                failure = e;
            } else {
                failure.addSuppressed(e);
            }
        }
        closed = true;
        if (failure != null) {
            throw failure;
        }
    }

    private Map<RecordKey, SyncRecord> readAllRecords() throws IOException {
        Map<RecordKey, SyncRecord> result = new TreeMap<>();
        if (!Files.exists(recordsDir)) {
            return result;
        }
        List<Path> files;
        try (Stream<Path> stream = Files.walk(recordsDir)) {
            files = stream
                .filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().endsWith(".json"))
                .sorted()
                .toList();
        }
        for (Path file : files) {
            try {
                SyncRecord record = SyncEnvelopeJson.decode(Files.readString(file, StandardCharsets.UTF_8));
                if (!file.getFileName().toString().equals(recordFileName(record.key()))) {
                    quarantine(file, new IOException("Record key/path mismatch"));
                    continue;
                }
                if (!record.matchesHash()) {
                    quarantine(file, new IOException("Record content hash mismatch"));
                    continue;
                }
                if (record.version().isEmpty()) {
                    quarantine(file, new IOException("Record has empty version vector"));
                    continue;
                }
                result.put(record.key(), record);
            } catch (IOException | RuntimeException e) {
                quarantine(file, e);
            }
        }
        return result;
    }

    private void writeMeta() throws IOException {
        JsonObject meta = new JsonObject();
        meta.addProperty("format", SyncEnvelopeJson.FORMAT_VERSION);
        meta.addProperty("replicaId", replicaId.toString());
        meta.addProperty("lastSequence", lastSequence);
        writeAtomically(metaPath, GSON.toJson(meta));
    }

    private Meta readMeta() throws IOException {
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(metaPath, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                throw new IOException("Sync store meta is not a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            int format = root.get("format").getAsInt();
            if (format != SyncEnvelopeJson.FORMAT_VERSION) {
                throw new IOException("Unsupported sync store meta format: " + format);
            }
            ReplicaId id = ReplicaId.parse(root.get("replicaId").getAsString());
            long sequence = root.get("lastSequence").getAsLong();
            if (sequence < 0L) {
                throw new IOException("Negative lastSequence in sync store meta");
            }
            return new Meta(id, sequence);
        } catch (RuntimeException e) {
            throw new IOException("Invalid sync store meta: " + metaPath, e);
        }
    }

    private Path recordPath(RecordKey key) {
        String hash = recordPathHash(key);
        return recordsDir.resolve(hash.substring(0, 2)).resolve(recordFileName(key));
    }

    private static String recordFileName(RecordKey key) {
        return recordPathHash(key) + ".json";
    }

    private static String recordPathHash(RecordKey key) {
        byte[] bytes = (key.type() + '\0' + key.id()).getBytes(StandardCharsets.UTF_8);
        return Hashes.sha256Hex(bytes);
    }

    private void quarantine(Path file, Exception error) {
        try {
            Files.createDirectories(corruptDir);
            Path target = corruptDir.resolve(timestampToken() + "-" + file.getFileName());
            Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
            LOG.log(System.Logger.Level.WARNING, "Quarantined corrupt sync record " + file + " -> " + target, error);
        } catch (IOException moveError) {
            LOG.log(System.Logger.Level.WARNING, "Failed to quarantine corrupt sync record " + file, error);
        }
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = Files.createTempFile(parent, target.getFileName().toString(), ".tmp");
        try {
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(
                temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING
            )) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static String timestampToken() {
        return System.currentTimeMillis() + "-" + NONCE.incrementAndGet();
    }

    private static String sanitizeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return "backup";
        }
        String safe = reason.replaceAll("[^A-Za-z0-9._-]", "_");
        return safe.length() > 48 ? safe.substring(0, 48) : safe;
    }

    private void ensureOpen() throws IOException {
        if (closed) {
            throw new IOException("Sync store is closed: " + root);
        }
    }

    private void ensureOpenUnchecked() {
        if (closed) {
            throw new IllegalStateException("Sync store is closed: " + root);
        }
    }

    private record Meta(ReplicaId replicaId, long lastSequence) {
    }
}
