package org.daylight.sonariaworld.common.sync;

import java.util.Objects;

/** Result returned by feature-specific payload validation hooks. */
public record ValidationResult(boolean valid, String reason) {
    private static final ValidationResult VALID = new ValidationResult(true, "");

    public ValidationResult {
        reason = reason == null ? "" : reason;
    }

    public static ValidationResult ok() {
        return VALID;
    }

    public static ValidationResult rejected(String reason) {
        Objects.requireNonNull(reason, "reason");
        return new ValidationResult(false, reason);
    }
}
