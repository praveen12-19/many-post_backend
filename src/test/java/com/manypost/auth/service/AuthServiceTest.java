package com.manypost.auth.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.manypost.auth.dto.LoginRequest;
import com.manypost.auth.dto.LoginResponse;
import com.manypost.common.config.AppProperties;
import com.manypost.common.exception.ApiException;
import com.manypost.common.exception.TooManyRequestsException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

class AuthServiceTest {

    private AppProperties props;
    private LoginRateLimiter rateLimiter;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        props = new AppProperties(
                "Asia/Kolkata",
                new AppProperties.Auth("admin", "$2a$10$hashedpw", "01234567890123456789012345678901", 12, 3, 15),
                null,
                null,
                null,
                null,
                null,
                null
        );
        rateLimiter = new LoginRateLimiter(props, Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneId.of("UTC")));

        PasswordEncoder testPasswordEncoder = new PasswordEncoder() {
            @Override
            public String encode(CharSequence rawPassword) {
                return "encoded_" + rawPassword;
            }

            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                return "secret123".equals(rawPassword.toString()) && "$2a$10$hashedpw".equals(encodedPassword);
            }
        };

        JwtEncoder testJwtEncoder = new JwtEncoder() {
            @Override
            public Jwt encode(JwtEncoderParameters parameters) {
                return Jwt.withTokenValue("mock-jwt-token")
                        .header("alg", "HS256")
                        .claim("sub", "admin")
                        .build();
            }
        };

        authService = new AuthService(props, testPasswordEncoder, testJwtEncoder, rateLimiter);
    }

    @Test
    void login_successfulCredentials_returnsToken() {
        LoginResponse response = authService.login(new LoginRequest("admin", "secret123"), "127.0.0.1");

        assertNotNull(response);
        assertEquals("mock-jwt-token", response.token());
        assertEquals("admin", response.username());
    }

    @Test
    void login_invalidCredentials_throwsAndBlocksAfterThreshold() {
        assertThrows(ApiException.class, () ->
                authService.login(new LoginRequest("admin", "wrong"), "10.0.0.1"));
        assertThrows(ApiException.class, () ->
                authService.login(new LoginRequest("admin", "wrong"), "10.0.0.1"));
        assertThrows(ApiException.class, () ->
                authService.login(new LoginRequest("admin", "wrong"), "10.0.0.1"));

        assertThrows(TooManyRequestsException.class, () ->
                authService.login(new LoginRequest("admin", "wrong"), "10.0.0.1"));
    }
}
