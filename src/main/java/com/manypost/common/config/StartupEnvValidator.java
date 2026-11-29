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

        if (!errors.isEmpty()) {
            throw new IllegalStateException("Missing or invalid required configuration: " + String.join("; ", errors));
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
