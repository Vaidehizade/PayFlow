package com.payflow.fraud.api;

import com.payflow.fraud.domain.FraudCheck;

import java.util.UUID;

public record FraudCheckResponse(UUID id, String decision, String reason) {

    public static FraudCheckResponse from(FraudCheck check) {
        return new FraudCheckResponse(check.getId(), check.getDecision().name(), check.getReason());
    }
}
