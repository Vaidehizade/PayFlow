package com.payflow.refund.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.refund.domain.RefundService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.UUID;

import static com.payflow.common.tracing.CorrelationIdFilter.MDC_KEY;

@RestController
@RequestMapping("/refunds")
public class RefundController {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final RefundService refundService;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public RefundController(RefundService refundService, ObjectMapper objectMapper, Validator validator) {
        this.refundService = refundService;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    @PostMapping
    public ResponseEntity<RefundResponse> createRefund(
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @RequestBody String rawBody) throws Exception {

        CreateRefundRequest request = objectMapper.readValue(rawBody, CreateRefundRequest.class);
        validate(request);

        RefundResponse response = refundService.createRefund(idempotencyKey, rawBody, request, MDC.get(MDC_KEY));
        HttpStatus status = "SUCCEEDED".equals(response.status()) ? HttpStatus.CREATED : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{id}")
    public RefundResponse getRefund(@PathVariable UUID id) {
        return refundService.getRefund(id);
    }

    private void validate(CreateRefundRequest request) {
        Set<ConstraintViolation<CreateRefundRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException(violations.iterator().next().getMessage());
        }
    }
}
