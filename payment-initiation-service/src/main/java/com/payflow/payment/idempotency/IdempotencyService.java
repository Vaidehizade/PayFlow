package com.payflow.payment.idempotency;

import com.payflow.common.idempotency.IdempotencyKeyReusedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Reserve-then-complete idempotency, safe under concurrency, without holding a DB transaction
 * open across the slow external gateway call:
 *
 *  1. {@link #reserve} (its own short transaction) either returns a cached response for a
 *     completed replay, or inserts an IN_PROGRESS row that acts as a lock other concurrent
 *     callers with the same key bounce off of.
 *  2. The caller does the slow work (calling Stripe) with NO transaction open.
 *  3. {@link #complete} (another short transaction) stores the final response against the key.
 *
 * The lease (leaseExpiresAt) exists so that if step 2 crashes the process, the "lock" isn't held
 * forever — a later caller with the same key is allowed to steal an expired lease and retry the
 * whole operation, rather than being stuck in CONFLICT indefinitely.
 */
@Service
public class IdempotencyService {

    private static final Duration LEASE_DURATION = Duration.ofSeconds(30);

    private final IdempotencyRecordRepository repository;

    public IdempotencyService(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public ReservationResult reserve(String idempotencyKey, String requestFingerprint) {
        Optional<IdempotencyRecord> existing = repository.findById(idempotencyKey);

        if (existing.isEmpty()) {
            try {
                repository.saveAndFlush(
                        new IdempotencyRecord(idempotencyKey, requestFingerprint, Instant.now().plus(LEASE_DURATION)));
                return ReservationResult.proceed();
            } catch (DataIntegrityViolationException raceLost) {
                throw new RequestInProgressException(idempotencyKey);
            }
        }

        IdempotencyRecord record = existing.get();
        if (!record.getRequestFingerprint().equals(requestFingerprint)) {
            throw new IdempotencyKeyReusedException(idempotencyKey);
        }

        if (record.getStatus() == IdempotencyStatus.COMPLETED) {
            return ReservationResult.replay(record.getResponseStatus(), record.getResponseBody());
        }

        // IN_PROGRESS: either a genuine concurrent duplicate, or a stale lease from a crashed request.
        if (record.getLeaseExpiresAt().isAfter(Instant.now())) {
            throw new RequestInProgressException(idempotencyKey);
        }

        record.reserve(requestFingerprint, Instant.now().plus(LEASE_DURATION));
        return ReservationResult.proceed();
    }

    @Transactional
    public void complete(String idempotencyKey, int responseStatus, String responseBody) {
        IdempotencyRecord record = repository.findById(idempotencyKey)
                .orElseThrow(() -> new IllegalStateException("Idempotency record vanished for key " + idempotencyKey));
        record.complete(responseStatus, responseBody);
    }
}
