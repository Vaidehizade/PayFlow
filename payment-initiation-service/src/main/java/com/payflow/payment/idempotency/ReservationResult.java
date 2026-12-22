package com.payflow.payment.idempotency;

public record ReservationResult(boolean replay, int cachedStatus, String cachedResponseBody) {

    public static ReservationResult proceed() {
        return new ReservationResult(false, 0, null);
    }

    public static ReservationResult replay(int status, String responseBody) {
        return new ReservationResult(true, status, responseBody);
    }
}
