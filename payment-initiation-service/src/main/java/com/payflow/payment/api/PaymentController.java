package com.payflow.payment.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.payment.domain.PaymentService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.payflow.common.tracing.CorrelationIdFilter.MDC_KEY;

@RestController
@RequestMapping("/payments")
public class PaymentController {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public PaymentController(PaymentService paymentService, ObjectMapper objectMapper, Validator validator) {
        this.paymentService = paymentService;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> createPayment(
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @RequestBody String rawBody) throws Exception {

        CreatePaymentRequest request = objectMapper.readValue(rawBody, CreatePaymentRequest.class);
        validate(request);

        PaymentResponse response = paymentService.createPayment(idempotencyKey, rawBody, request, MDC.get(MDC_KEY));
        HttpStatus status = "FAILED".equals(response.status()) ? HttpStatus.UNPROCESSABLE_ENTITY : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{id}")
    public PaymentResponse getPayment(@PathVariable UUID id) {
        return paymentService.getPayment(id);
    }

    @GetMapping(params = "status=FAILED")
    public List<PaymentResponse> listFailedPayments(
            @RequestParam(defaultValue = "PT24H") String sinceDuration,
            @RequestParam(defaultValue = "50") int limit) {
        Instant since = Instant.now().minus(Duration.parse(sinceDuration));
        return paymentService.listFailedPayments(since, limit);
    }

    private void validate(CreatePaymentRequest request) {
        // The body is deserialized by hand (we need the raw bytes for the idempotency fingerprint
        // too), so Spring's automatic @Valid triggering doesn't apply — run Bean Validation explicitly.
        Set<ConstraintViolation<CreatePaymentRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException(violations.iterator().next().getMessage());
        }
    }
}
