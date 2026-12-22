package com.payflow.gateway.auth;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthControllerTest {

    private final JwtService jwtService = new JwtService(
            "test-only-signing-key-at-least-32-bytes-long-for-hs256", 60);
    private final AuthController controller = new AuthController(jwtService, "demo", "demo123");

    @Test
    void correctCredentialsReturnAValidToken() {
        LoginResponse response = controller.login(new LoginRequest("demo", "demo123"));

        assertThat(jwtService.isValid(response.token())).isTrue();
        assertThat(response.expiresInSeconds()).isEqualTo(3600);
    }

    @Test
    void wrongPasswordIsRejected() {
        assertThatThrownBy(() -> controller.login(new LoginRequest("demo", "wrong")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("401");
    }

    @Test
    void unknownUsernameIsRejected() {
        assertThatThrownBy(() -> controller.login(new LoginRequest("not-the-demo-user", "demo123")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("401");
    }
}
