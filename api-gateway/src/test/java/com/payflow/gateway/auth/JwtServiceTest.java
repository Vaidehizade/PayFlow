package com.payflow.gateway.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private final JwtService jwtService = new JwtService(
            "test-only-signing-key-at-least-32-bytes-long-for-hs256", 60);

    @Test
    void aTokenItSignsIsValid() {
        String token = jwtService.generateToken("demo");

        assertThat(jwtService.isValid(token)).isTrue();
    }

    @Test
    void rejectsATokenSignedWithADifferentKey() {
        JwtService otherService = new JwtService(
                "a-completely-different-signing-key-also-at-least-32-bytes", 60);
        String token = otherService.generateToken("demo");

        assertThat(jwtService.isValid(token)).isFalse();
    }

    @Test
    void rejectsGarbage() {
        assertThat(jwtService.isValid("not-a-jwt-at-all")).isFalse();
    }

    @Test
    void rejectsAnEmptyToken() {
        assertThat(jwtService.isValid("")).isFalse();
    }
}
