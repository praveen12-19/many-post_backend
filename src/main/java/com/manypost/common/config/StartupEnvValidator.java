package com.manypost.common.config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class StartupEnvValidator implements ApplicationRunner {

    private final AppProperties props;
    private final Environment environment;

    public StartupEnvValidator(AppProperties props, Environment environment) {
        this.props = props;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (Arrays.asList(environment.getActiveProfiles()).contains("test")) {
            return;
        }

        List<String> errors = new ArrayList<>();
        if (props.auth() == null || !StringUtils.hasText(props.auth().username())) {
            errors.add("ADMIN_USERNAME is missing");
        }
        if (props.auth() == null || !StringUtils.hasText(props.auth().passwordHash())) {
            errors.add("ADMIN_PASSWORD_HASH is missing");
        }
        if (props.auth() == null || !StringUtils.hasText(props.auth().jwtSecret())
                || props.auth().jwtSecret().getBytes(StandardCharsets.UTF_8).length < 32) {
            errors.add("JWT_SECRET must be at least 32 bytes");
        }
        if (props.security() == null || !isValidAesKey(props.security().tokenEncryptionKey())) {
            errors.add("TOKEN_ENCRYPTION_KEY must be a valid base64-encoded 32-byte key");
        }

        validateStorage(errors);
        validateNexora(errors);

        if (!errors.isEmpty()) {
            throw new IllegalStateException("Missing or invalid required configuration: " + String.join("; ", errors));
        }
    }

    private void validateStorage(List<String> errors) {
        String provider = props.storage() != null && StringUtils.hasText(props.storage().provider())
                ? props.storage().provider().trim().toLowerCase()
                : "cloudinary";

        if ("cloudinary".equals(provider)) {
            AppProperties.Storage.Cloudinary cloudinary = props.storage() != null ? props.storage().cloudinary() : null;
            if (cloudinary == null || !StringUtils.hasText(cloudinary.cloudName())) {
                errors.add("CLOUDINARY_CLOUD_NAME is missing");
            }
            if (cloudinary == null || !StringUtils.hasText(cloudinary.apiKey())) {
                errors.add("CLOUDINARY_API_KEY is missing");
            }
            if (cloudinary == null || !StringUtils.hasText(cloudinary.apiSecret())) {
                errors.add("CLOUDINARY_API_SECRET is missing");
            }
        } else if ("r2".equals(provider)) {
            AppProperties.Storage.R2 r2 = props.storage() != null ? props.storage().r2() : null;
            if (r2 == null || !StringUtils.hasText(r2.accountId())) {
                errors.add("R2_ACCOUNT_ID is missing");
            }
            if (r2 == null || !StringUtils.hasText(r2.accessKey())) {
                errors.add("R2_ACCESS_KEY is missing");
            }
            if (r2 == null || !StringUtils.hasText(r2.secretKey())) {
                errors.add("R2_SECRET_KEY is missing");
            }
            if (r2 == null || !StringUtils.hasText(r2.bucket())) {
                errors.add("R2_BUCKET is missing");
            }
            if (r2 == null || !StringUtils.hasText(r2.publicBaseUrl())) {
                errors.add("R2_PUBLIC_BASE_URL is missing");
            }
        } else {
            errors.add("STORAGE_PROVIDER must be 'cloudinary' or 'r2'");
        }
    }

    private void validateNexora(List<String> errors) {
        AppProperties.Nexora nexora = props.nexora();
        if (nexora == null || !nexora.syncEnabled()) {
            return;
        }
        if (!StringUtils.hasText(nexora.apiUrl())) {
            errors.add("NEXORA_API_URL is required when NEXORA_SYNC_ENABLED=true");
        }
        if (!StringUtils.hasText(nexora.apiKey())) {
            errors.add("NEXORA_API_KEY is required when NEXORA_SYNC_ENABLED=true");
        }
    }

    private boolean isValidAesKey(String base64Key) {
        if (!StringUtils.hasText(base64Key)) {
            return false;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(base64Key.trim());
            return decoded.length == 32;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
