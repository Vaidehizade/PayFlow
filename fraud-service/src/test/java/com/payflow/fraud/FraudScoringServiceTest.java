package com.payflow.fraud;

import com.payflow.fraud.domain.FraudCheck;
import com.payflow.fraud.domain.FraudCheckRepository;
import com.payflow.fraud.domain.FraudDecision;
import com.payflow.fraud.domain.FraudScoringService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FraudScoringServiceTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final FraudCheckRepository fraudCheckRepository = mock(FraudCheckRepository.class);
    private final FraudScoringService service = new FraudScoringService(redisTemplate, fraudCheckRepository);

    @Test
    void allowsANormalCharge() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);

        FraudCheck check = service.score("cust-1", 2500, "usd");

        assertThat(check.getDecision()).isEqualTo(FraudDecision.ALLOW);
        assertThat(check.getReason()).isEqualTo("within_normal_limits");
        verify(fraudCheckRepository).save(check);
    }

    @Test
    void blocksAChargeOverTheAmountThreshold() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);

        FraudCheck check = service.score("cust-1", 500_000, "usd");

        assertThat(check.getDecision()).isEqualTo(FraudDecision.BLOCK);
        assertThat(check.getReason()).isEqualTo("amount_exceeds_threshold");
    }

    @Test
    void blocksAChargeThatExceedsTheVelocityLimit() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(6L);

        FraudCheck check = service.score("cust-1", 1000, "usd");

        assertThat(check.getDecision()).isEqualTo(FraudDecision.BLOCK);
        assertThat(check.getReason()).isEqualTo("velocity_exceeded");
    }

    @Test
    void setsAnExpiryOnlyOnTheFirstChargeInAWindow() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);

        service.score("cust-1", 1000, "usd");

        verify(redisTemplate).expire(eq("fraud:velocity:cust-1"), any());
    }
}
