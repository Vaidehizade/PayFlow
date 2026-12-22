package com.payflow.gateway.auth;

public record LoginResponse(String token, long expiresInSeconds) {
}
