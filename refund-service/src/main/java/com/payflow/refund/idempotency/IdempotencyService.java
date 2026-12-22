package com.payflow.refund.idempotency;

import com.payflow.common.idempotency.IdempotencyKeyReusedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** See payment-initiation-service's IdempotencyService for the full reserve/complete rationale — identical pattern, applied here to POST /refunds. */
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
