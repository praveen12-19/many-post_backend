package com.manypost.common.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String timezone,
        Auth auth,
        Cors cors,
        Security security,
        Storage storage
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

    public record Storage(
            String provider,
            int retentionDays,
            Cloudinary cloudinary,
            R2 r2
    ) {
        public record Cloudinary(
                String cloudName,
                String apiKey,
                String apiSecret
        ) {}

        public record R2(
                String accountId,
                String accessKey,
                String secretKey,
                String bucket,
                String publicBaseUrl
        ) {}
    }
}
