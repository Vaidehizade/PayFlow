package com.payflow.fraud.api;

import com.payflow.fraud.domain.FraudCheck;
import com.payflow.fraud.domain.FraudCheckRepository;
import com.payflow.fraud.domain.FraudScoringService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/fraud")
public class FraudController {

    private final FraudScoringService fraudScoringService;
    private final FraudCheckRepository fraudCheckRepository;

    public FraudController(FraudScoringService fraudScoringService, FraudCheckRepository fraudCheckRepository) {
        this.fraudScoringService = fraudScoringService;
        this.fraudCheckRepository = fraudCheckRepository;
    }

    @PostMapping("/score")
    public FraudCheckResponse score(@Valid @RequestBody FraudCheckRequest request) {
        FraudCheck check = fraudScoringService.score(request.customerId(), request.amountMinor(), request.currency());
        return FraudCheckResponse.from(check);
    }

    /** Ops-facing audit trail — same pattern as the webhook delivery log in notification-service. */
    @GetMapping("/checks")
    public List<FraudCheckResponse> recentChecks() {
        return fraudCheckRepository.findTop50ByOrderByCreatedAtDesc().stream()
                .map(FraudCheckResponse::from)
                .toList();
    }
}
