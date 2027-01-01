package org.daylight.sonariaworld.common.sync;

import java.util.List;

/**
 * Result of comparing the local store with a remote manifest. {@code toSend} contains full local
 * records to transfer; {@code toRequest} lists keys whose remote records are needed locally.
 */
public record SyncPlan(List<SyncRecord> toSend, List<RecordKey> toRequest) {
    public SyncPlan {
        toSend = List.copyOf(toSend);
        toRequest = List.copyOf(toRequest);
    }

    public boolean isEmpty() {
        return toSend.isEmpty() && toRequest.isEmpty();
    }
}
