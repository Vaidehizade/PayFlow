package com.payflow.payment.repository;

import com.payflow.payment.domain.Payment;
import com.payflow.payment.domain.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    List<Payment> findByStatusAndCreatedAtAfterOrderByCreatedAtDesc(PaymentStatus status, Instant since);
}
