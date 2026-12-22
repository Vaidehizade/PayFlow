package com.payflow.gateway.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * A single hardcoded demo user — this is a sandbox, not a real identity provider. Not a gateway
 * ROUTE (see application.yml: there is no "auth" route), so JwtAuthenticationFilter — a
 * GlobalFilter, which Spring Cloud Gateway only invokes for matched routes — never runs for this
 * path, and login needs no special-case exemption to stay reachable without a token.
 */
@RestController
public class AuthController {

    private final JwtService jwtService;
    private final String demoUsername;
    private final String demoPassword;

    public AuthController(JwtService jwtService,
                           @Value("${payflow.auth.demo-username}") String demoUsername,
                           @Value("${payflow.auth.demo-password}") String demoPassword) {
        this.jwtService = jwtService;
        this.demoUsername = demoUsername;
        this.demoPassword = demoPassword;
    }

    @PostMapping("/api/auth/login")
    public LoginResponse login(@RequestBody LoginRequest request) {
        if (!constantTimeEquals(request.username(), demoUsername) || !constantTimeEquals(request.password(), demoPassword)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
        String token = jwtService.generateToken(request.username());
        return new LoginResponse(token, jwtService.expirationSeconds());
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
