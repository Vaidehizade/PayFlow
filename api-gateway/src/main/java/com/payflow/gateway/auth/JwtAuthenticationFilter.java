package com.payflow.gateway.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Gates every proxied backend route behind a valid JWT. A GlobalFilter only runs for a MATCHED
 * gateway route (see Spring Cloud Gateway's FilteringWebHandler) — /api/auth/login has no route
 * of its own (AuthController handles it directly), so it never passes through this filter and
 * needs no special-case exemption to stay reachable without a token. A real browser's CORS
 * preflight (OPTIONS) never carries the application's Authorization header either, so it's
 * exempted explicitly rather than rejected before the real request ever gets a chance to run.
 *
 * The token may also arrive as a "?token=" query parameter: the browser's native EventSource
 * API (used for the live notifications SSE stream) cannot set custom request headers at all, so
 * a header-only check would make that one route unauthenticatable from a real browser. This is
 * the standard workaround for that specific limitation, not a general alternative to the header.
 */
@Component
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(JwtService jwtService, ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (exchange.getRequest().getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }

        String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        String token = (header != null && header.startsWith(BEARER_PREFIX))
                ? header.substring(BEARER_PREFIX.length())
                : exchange.getRequest().getQueryParams().getFirst("token");

        if (token == null || !jwtService.isValid(token)) {
            return unauthorized(exchange);
        }
        return chain.filter(exchange);
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = writeJson(Map.of(
                "status", 401,
                "code", "MISSING_OR_INVALID_TOKEN",
                "message", "A valid 'Authorization: Bearer <token>' header is required. POST /api/auth/login to obtain one."));
        DataBuffer buffer = response.bufferFactory().wrap(body);
        return response.writeWith(Mono.just(buffer));
    }

    private byte[] writeJson(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsBytes(body);
        } catch (Exception e) {
            return "{\"status\":401,\"code\":\"MISSING_OR_INVALID_TOKEN\"}".getBytes(StandardCharsets.UTF_8);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }
}
