package com.payflow.payment.fraud;

public record FraudCheckResult(boolean blocked, String reason) {

    public static FraudCheckResult allow(String reason) {
        return new FraudCheckResult(false, reason);
    }

    public static FraudCheckResult block(String reason) {
        return new FraudCheckResult(true, reason);
    }
}
