package com.manypost.common.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String timezone,
        Auth auth,
        Cors cors,
        Security security
) {
    public record Auth(
            String username,
            String passwordHash,
            String jwtSecret,
            long jwtExpirationHours,
            int loginMaxAttempts,
            int loginWindowMinutes
    ) {}

    public record Cors(List<String> allowedOrigins) {}

    public record Security(String tokenEncryptionKey) {}
}
