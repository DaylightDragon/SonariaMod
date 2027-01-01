package org.daylight.sonariaworld.common.sync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

/** JSON encoding of the generic sync envelope used by the default file storage. */
final class SyncEnvelopeJson {
    static final int FORMAT_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private SyncEnvelopeJson() {
    }

    static String encode(SyncRecord record) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT_VERSION);
        JsonObject key = new JsonObject();
        key.addProperty("type", record.key().type());
        key.addProperty("id", record.key().id());
        root.add("key", key);
        JsonObject version = new JsonObject();
        for (Map.Entry<ReplicaId, Long> entry : record.version().entries().entrySet()) {
            version.addProperty(entry.getKey().toString(), entry.getValue());
        }
        root.add("version", version);
        root.addProperty("updatedAt", record.updatedAt());
        root.addProperty("contentHash", record.contentHash());
        root.addProperty("deleted", record.deleted());
        root.addProperty("payload", Base64.getEncoder().encodeToString(record.payload()));
        return GSON.toJson(root);
    }

    static SyncRecord decode(String json) throws IOException {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                throw new IOException("Sync record envelope is not a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            int format = requiredInt(root, "format");
            if (format != FORMAT_VERSION) {
                throw new IOException("Unsupported sync envelope format: " + format);
            }
            JsonObject keyObject = requiredObject(root, "key");
            RecordKey key = new RecordKey(requiredString(keyObject, "type"), requiredString(keyObject, "id"));
            JsonObject versionObject = requiredObject(root, "version");
            Map<ReplicaId, Long> versionEntries = new TreeMap<>();
            for (Map.Entry<String, JsonElement> entry : versionObject.entrySet()) {
                if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isNumber()) {
                    throw new IOException("Invalid version counter for replica " + entry.getKey());
                }
                versionEntries.put(ReplicaId.parse(entry.getKey()), entry.getValue().getAsLong());
            }
            VersionVector version = VersionVector.of(versionEntries);
            long updatedAt = requiredLong(root, "updatedAt");
            String contentHash = requiredString(root, "contentHash");
            boolean deleted = root.has("deleted") && root.get("deleted").getAsBoolean();
            String payloadBase64 = root.has("payload") ? requiredString(root, "payload") : "";
            byte[] payload = Base64.getDecoder().decode(payloadBase64);
            return new SyncRecord(key, version, updatedAt, contentHash, payload, deleted);
        } catch (JsonParseException | IllegalArgumentException | IllegalStateException e) {
            throw new IOException("Invalid sync record envelope: " + e.getMessage(), e);
        }
    }

    static String encodeConflict(SyncRecord local, SyncRecord remote) {
        JsonObject root = new JsonObject();
        root.add("local", JsonParser.parseString(encode(local)).getAsJsonObject());
        root.add("remote", JsonParser.parseString(encode(remote)).getAsJsonObject());
        root.addProperty("storedAt", System.currentTimeMillis());
        return GSON.toJson(root);
    }

    private static JsonObject requiredObject(JsonObject root, String field) throws IOException {
        JsonElement element = root.get(field);
        if (element == null || !element.isJsonObject()) {
            throw new IOException("Missing object field '" + field + "'");
        }
        return element.getAsJsonObject();
    }

    private static String requiredString(JsonObject root, String field) throws IOException {
        JsonElement element = root.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IOException("Missing string field '" + field + "'");
        }
        return element.getAsString();
    }

    private static int requiredInt(JsonObject root, String field) throws IOException {
        JsonElement element = root.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Missing numeric field '" + field + "'");
        }
        return element.getAsInt();
    }

    private static long requiredLong(JsonObject root, String field) throws IOException {
        JsonElement element = root.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Missing numeric field '" + field + "'");
        }
        return element.getAsLong();
    }
}
