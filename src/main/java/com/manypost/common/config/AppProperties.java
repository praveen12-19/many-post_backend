package com.manypost.common.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
                String timezone,
                Auth auth,
                Cors cors,
                Security security,
                Storage storage,
                Media media,
                Ai ai,
                Telegram telegram,
                Meta meta,
                Google google,
                Scheduler scheduler,
                Nexora nexora) {
        @ConstructorBinding
        public AppProperties {
        }

        public AppProperties(
                        String timezone,
                        Auth auth,
                        Cors cors,
                        Security security,
                        Storage storage,
                        Media media,
                        Ai ai,
                        Telegram telegram) {
                this(timezone, auth, cors, security, storage, media, ai, telegram, null, null, new Scheduler(true),
                                null);
        }

        public AppProperties(
                        String timezone,
                        Auth auth,
                        Cors cors,
                        Security security,
                        Storage storage,
                        Media media,
                        Ai ai,
                        Telegram telegram,
                        Meta meta,
                        Google google,
                        Scheduler scheduler) {
                this(timezone, auth, cors, security, storage, media, ai, telegram, meta, google, scheduler, null);
        }

        public record Auth(
                        String username,
                        String passwordHash,
                        String jwtSecret,
                        long jwtExpirationHours,
                        int loginMaxAttempts,
                        int loginWindowMinutes) {
        }

        public record Cors(List<String> allowedOrigins) {
        }

        public record Security(String tokenEncryptionKey) {
        }

        public record Storage(
                        String provider,
                        int retentionDays,
                        Cloudinary cloudinary,
                        R2 r2) {
                public record Cloudinary(
                                String cloudName,
                                String apiKey,
                                String apiSecret) {
                }

                public record R2(
                                String accountId,
                                String accessKey,
                                String secretKey,
                                String bucket,
                                String publicBaseUrl) {
                }
        }

        public record Media(
                        String ffmpegPath,
                        String ffprobePath,
                        int timeoutSeconds,
                        boolean processingEnabled) {
        }

        public record Ai(
                        String apiKey,
                        String model,
                        Groq groq,
                        Ollama ollama) {
                @ConstructorBinding
                public Ai {
                }

                public Ai(String apiKey, String model) {
                        this(apiKey, model, null, null);
                }

                public record Groq(
                                String apiKey,
                                String model,
                                String visionModel,
                                String baseUrl) {
                }

                public record Ollama(
                                boolean enabled,
                                String baseUrl,
                                String model,
                                String visionModel) {
                }
        }

        public record Telegram(
                        String botToken,
                        String ownerChatId,
                        String mode,
                        String webhookSecret,
                        boolean pollingEnabled) {
        }

        public record Meta(
                        String appId,
                        String appSecret,
                        String longLivedToken,
                        String igUserId,
                        String pageId) {
        }

        public record Google(
                        String clientId,
                        String clientSecret,
                        String redirectUri) {
        }

        public record Scheduler(
                        boolean enabled) {
        }

        public record Nexora(
                        boolean syncEnabled,
                        String apiUrl,
                        String apiKey) {
        }
}
