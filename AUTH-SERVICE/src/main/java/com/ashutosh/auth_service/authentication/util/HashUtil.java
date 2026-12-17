package com.ashutosh.auth_service.authentication.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class HashUtil {

    /**
     * Thread-local SHA-256 digest pool.
     * {@link MessageDigest} is NOT thread-safe but is cheap per-thread.
     * Pooling via ThreadLocal eliminates repeated JCA provider lookups under concurrency.
     */
    private static final ThreadLocal<MessageDigest> SHA256_DIGEST = ThreadLocal.withInitial(() -> {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not supported on this JVM", e);
        }
    });

    public static String sha256(String input) {
        MessageDigest digest = SHA256_DIGEST.get();
        digest.reset(); // Must reset before reuse — ThreadLocal retains state between calls
        byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder hexString = new StringBuilder(64);
        for (byte b : hash) {
            hexString.append(String.format("%02x", b));
        }
        return hexString.toString();
    }
}
