package org.daylight.sonariaworld.common.sync;

import java.util.Objects;

/**
 * Decides what to do with causally concurrent versions of the same record. The engine archives both
 * versions in the conflict folder before applying any decision, so even automatic policies keep a
 * recoverable copy of the losing branch.
 */
@FunctionalInterface
public interface ConflictResolver {
    enum Decision {
        KEEP_LOCAL,
        ACCEPT_REMOTE,
        DEFER
    }

    Decision resolve(SyncRecord local, SyncRecord remote);

    static ConflictResolver keepLocal() {
        return (local, remote) -> Decision.KEEP_LOCAL;
    }

    static ConflictResolver defer() {
        return (local, remote) -> Decision.DEFER;
    }

    /**
     * Deterministic symmetric fallback: newer {@code updatedAt} wins, then content hash, then
     * version vector string. Both replicas therefore converge to the same winner. Wall-clock time
     * is only a heuristic; conflict archives remain available for recovery or a future UI.
     */
    static ConflictResolver lastUpdatedWins() {
        return (local, remote) -> {
            Objects.requireNonNull(local, "local");
            Objects.requireNonNull(remote, "remote");
            if (remote.updatedAt() != local.updatedAt()) {
                return remote.updatedAt() > local.updatedAt() ? Decision.ACCEPT_REMOTE : Decision.KEEP_LOCAL;
            }
            int hashCompare = remote.contentHash().compareTo(local.contentHash());
            if (hashCompare != 0) {
                return hashCompare > 0 ? Decision.ACCEPT_REMOTE : Decision.KEEP_LOCAL;
            }
            boolean remoteDeleted = remote.deleted();
            boolean localDeleted = local.deleted();
            if (remoteDeleted != localDeleted) {
                return Boolean.compare(remoteDeleted, localDeleted) > 0 ? Decision.ACCEPT_REMOTE : Decision.KEEP_LOCAL;
            }
            int versionCompare = remote.version().toString().compareTo(local.version().toString());
            return versionCompare > 0 ? Decision.ACCEPT_REMOTE : Decision.KEEP_LOCAL;
        };
    }
}
