package org.daylight.sonariaworld.common.sync;

public record ApplyResult(Status status, String reason) {
    public enum Status {
        APPLIED,
        UP_TO_DATE,
        IGNORED_OLD,
        CONFLICT_KEPT_LOCAL,
        CONFLICT_ACCEPTED_REMOTE,
        REJECTED
    }

    public ApplyResult {
        reason = reason == null ? "" : reason;
    }

    public static ApplyResult of(Status status, String reason) {
        return new ApplyResult(status, reason);
    }

    public boolean changedLocalStore() {
        return status == Status.APPLIED || status == Status.CONFLICT_ACCEPTED_REMOTE;
    }

    public boolean accepted() {
        return status != Status.REJECTED;
    }
}
