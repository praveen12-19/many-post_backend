package com.manypost.auth.service;

import com.manypost.auth.dto.LoginRequest;
import com.manypost.auth.dto.LoginResponse;
import com.manypost.common.config.AppProperties;
import com.manypost.common.exception.ApiException;
import com.manypost.common.exception.TooManyRequestsException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AppProperties props;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final LoginRateLimiter rateLimiter;

    public AuthService(
            AppProperties props,
            PasswordEncoder passwordEncoder,
            JwtEncoder jwtEncoder,
            LoginRateLimiter rateLimiter
    ) {
        this.props = props;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.rateLimiter = rateLimiter;
    }

    public LoginResponse login(LoginRequest request, String clientIp) {
        if (rateLimiter.isBlocked(clientIp)) {
            throw new TooManyRequestsException("Too many failed login attempts. Try again later.");
        }

        String expectedUser = props.auth().username();
        String expectedHash = props.auth().passwordHash();
        boolean usernameMatches = expectedUser != null
                && MessageDigest.isEqual(
                        expectedUser.getBytes(StandardCharsets.UTF_8),
                        request.username().getBytes(StandardCharsets.UTF_8)
                );
        boolean passwordMatches = expectedHash != null
                && passwordEncoder.matches(request.password(), expectedHash);

        if (!usernameMatches || !passwordMatches) {
            rateLimiter.recordFailure(clientIp);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid username or password");
        }

        rateLimiter.reset(clientIp);
        Instant now = Instant.now();
        long hours = props.auth().jwtExpirationHours() > 0 ? props.auth().jwtExpirationHours() : 12;
        Instant expiresAt = now.plus(hours, ChronoUnit.HOURS);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("many-post")
                .subject(expectedUser)
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim("role", "ADMIN")
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new LoginResponse(token, expiresAt, expectedUser);
    }
}
