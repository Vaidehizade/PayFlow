package com.payflow.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * A plain {@link CorsWebFilter}, not {@code spring.cloud.gateway.globalcors} — that property
 * only takes effect for requests Spring Cloud Gateway actually routes to a backend service.
 * POST /api/auth/login is deliberately NOT a gateway route (AuthController answers it directly,
 * so the JWT filter — itself a route-scoped GlobalFilter — never has to special-case exempting
 * it), which means a route-scoped CORS policy would never apply to it either: the browser's
 * preflight for it would hit Spring WebFlux's own default "no CORS configuration for this
 * handler" 403, and the real request would never even be sent. A WebFilter runs ahead of routing
 * for every request regardless of whether a route eventually matches, so this is the one place a
 * single CORS policy actually covers both routed and locally-handled paths.
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsWebFilter corsWebFilter() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(List.of("*"));
        configuration.setAllowedMethods(List.of("*"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return new CorsWebFilter(source);
    }
}
