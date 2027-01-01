package org.daylight.sonariaworld.common.sync;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Small hashing helper shared by the data-agnostic sync foundation. */
public final class Hashes {
    private Hashes() {
    }

    public static String sha256Hex(byte[] data) {
        Objects.requireNonNull(data, "data");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
