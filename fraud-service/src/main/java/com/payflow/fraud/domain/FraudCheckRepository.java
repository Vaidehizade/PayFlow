package com.payflow.fraud.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FraudCheckRepository extends JpaRepository<FraudCheck, UUID> {

    List<FraudCheck> findTop50ByOrderByCreatedAtDesc();
}
