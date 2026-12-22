package com.payflow.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

/**
 * Token-bucket rate limiting backed by Redis (RedisRateLimiter, wired per-route in
 * application.yml) so the limit is enforced correctly across every gateway instance, not just
 * per-instance in memory — the usual reason to centralize this in a shared store once there's
 * more than one gateway pod. Keyed by remote address here (good enough for a demo); a
 * production system would key by authenticated customer/API-key instead.
 */
@Configuration
public class RateLimiterConfig {

    @Bean
    public KeyResolver remoteAddressKeyResolver() {
        return exchange -> Mono.justOrEmpty(exchange.getRequest().getRemoteAddress())
                .map(address -> address.getAddress().getHostAddress())
                .defaultIfEmpty("unknown");
    }
}
