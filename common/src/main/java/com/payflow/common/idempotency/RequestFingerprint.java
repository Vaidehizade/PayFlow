package com.payflow.common.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Hashes a request body so an Idempotency-Key replay can be verified, not just trusted.
 *
 * Storing the key alone would let a caller reuse the same Idempotency-Key for a *different*
 * request body (e.g. same key, different amount) and silently get back a stale cached response
 * for the wrong payment. Comparing a SHA-256 fingerprint of the body on replay turns that into a
 * loud 409 Conflict instead of a silent correctness bug.
 */
public final class RequestFingerprint {

    private RequestFingerprint() {
    }

    public static String sha256(String rawBody) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawBody.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available on this JVM", e);
        }
    }
}
