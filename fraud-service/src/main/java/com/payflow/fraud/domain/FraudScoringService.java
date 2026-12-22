package com.payflow.fraud.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Deliberately simple heuristics, not a real ML model — the point of this service is to
 * demonstrate the *integration pattern* (a new synchronous pre-charge dependency with its own
 * circuit breaker on the caller's side), not fraud-detection sophistication. Two checks:
 *   1. a flat amount threshold (anything this large gets a human to look at it first)
 *   2. a Redis-backed sliding-window velocity counter (too many charges too fast for one customer)
 */
@Service
public class FraudScoringService {

    private static final Logger log = LoggerFactory.getLogger(FraudScoringService.class);

    /** $5,000.00 in minor units — arbitrary but illustrative; a real system would tune this per MCC/currency. */
    private static final long AMOUNT_THRESHOLD_MINOR = 500_000L;
    private static final int VELOCITY_LIMIT = 5;
    private static final Duration VELOCITY_WINDOW = Duration.ofSeconds(60);

    private final StringRedisTemplate redisTemplate;
    private final FraudCheckRepository fraudCheckRepository;

    public FraudScoringService(StringRedisTemplate redisTemplate, FraudCheckRepository fraudCheckRepository) {
        this.redisTemplate = redisTemplate;
        this.fraudCheckRepository = fraudCheckRepository;
    }

    public FraudCheck score(String customerId, long amountMinor, String currency) {
        FraudDecision decision = FraudDecision.ALLOW;
        String reason = "within_normal_limits";

        if (amountMinor >= AMOUNT_THRESHOLD_MINOR) {
            decision = FraudDecision.BLOCK;
            reason = "amount_exceeds_threshold";
        } else if (tooManyRecentCharges(customerId)) {
            decision = FraudDecision.BLOCK;
            reason = "velocity_exceeded";
        }

        FraudCheck check = new FraudCheck(customerId, amountMinor, currency, decision, reason);
        fraudCheckRepository.save(check);
        log.info("Fraud check for customer={} amount={} -> {} ({})", customerId, amountMinor, decision, reason);
        return check;
    }

    private boolean tooManyRecentCharges(String customerId) {
        String key = "fraud:velocity:" + customerId;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, VELOCITY_WINDOW);
        }
        return count != null && count > VELOCITY_LIMIT;
    }
}
