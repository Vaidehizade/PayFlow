package com.payflow.payment.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;

/** idempotencyKey IS the @Id, so findById(key) from JpaRepository is all callers need. */
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> {
}
