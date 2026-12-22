package com.payflow.common.error;

import java.time.Instant;

/** Uniform error body returned by every PayFlow service. */
public record ApiError(
        Instant timestamp,
        int status,
        String code,
        String message,
        String correlationId
) {
}
