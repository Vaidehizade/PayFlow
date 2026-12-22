package com.payflow.rag.api;

import java.util.List;
import java.util.UUID;

public record AskResponse(
        UUID questionId,
        String answer,
        List<String> sources,
        String liveTransactionStatus,
        String liveTransactionFailureCode,
        double confidence,
        boolean grounded
) {
}
