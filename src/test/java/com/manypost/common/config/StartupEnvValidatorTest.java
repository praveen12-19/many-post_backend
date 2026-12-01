package com.manypost.common.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class StartupEnvValidatorTest {

    private static final AppProperties.Auth VALID_AUTH = new AppProperties.Auth(
            "admin", "$2a$10$hash", "01234567890123456789012345678901", 12, 5, 15
    );
    private static final AppProperties.Security VALID_SEC = new AppProperties.Security(
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    );

    @Test
    void cloudinaryProvider_succeedsWithoutR2Vars_andFailsWhenCloudinaryMissing() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "prod");

        AppProperties validProps = new AppProperties(
                "Asia/Kolkata", VALID_AUTH, null, VALID_SEC,
                new AppProperties.Storage(
                        "cloudinary", 2,
                        new AppProperties.Storage.Cloudinary("cloud", "key", "secret"),
                        null
                ),
                null,
                null,
                null
        );
        assertDoesNotThrow(() -> new StartupEnvValidator(validProps, env).run(null));

        AppProperties missingCloudinary = new AppProperties(
                "Asia/Kolkata", VALID_AUTH, null, VALID_SEC,
                new AppProperties.Storage("cloudinary", 2, null, null),
                null,
                null,
                null
        );
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                new StartupEnvValidator(missingCloudinary, env).run(null));
        assertTrue(ex.getMessage().contains("CLOUDINARY_CLOUD_NAME"));
    }

    @Test
    void r2Provider_requiresR2VarsOnly() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "prod");

        AppProperties missingR2 = new AppProperties(
                "Asia/Kolkata", VALID_AUTH, null, VALID_SEC,
                new AppProperties.Storage("r2", 2, null, null),
                null,
                null,
                null
        );
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                new StartupEnvValidator(missingR2, env).run(null));
        assertTrue(ex.getMessage().contains("R2_ACCOUNT_ID"));

        AppProperties validR2 = new AppProperties(
                "Asia/Kolkata", VALID_AUTH, null, VALID_SEC,
                new AppProperties.Storage(
                        "r2", 2, null,
                        new AppProperties.Storage.R2("acc", "ak", "sk", "bucket", "https://cdn.example.com")
                ),
                null,
                null,
                null
        );
        assertDoesNotThrow(() -> new StartupEnvValidator(validR2, env).run(null));
    }

    @Test
    void nexoraSyncEnabled_requiresApiUrlAndApiKey() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        AppProperties missingNexora = new AppProperties(
                "Asia/Kolkata", VALID_AUTH, null, VALID_SEC,
                new AppProperties.Storage(
                        "cloudinary", 2,
                        new AppProperties.Storage.Cloudinary("cloud", "key", "secret"),
                        null
                ),
                null, null, null, null, null,
                new AppProperties.Scheduler(true),
                new AppProperties.Nexora(true, "", "")
        );
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                new StartupEnvValidator(missingNexora, env).run(null));
        assertTrue(ex.getMessage().contains("NEXORA_API_URL"));
        assertTrue(ex.getMessage().contains("NEXORA_API_KEY"));
    }
}
