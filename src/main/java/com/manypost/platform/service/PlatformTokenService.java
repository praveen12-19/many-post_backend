package com.manypost.platform.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.Platform;
import com.manypost.common.security.TokenCryptoService;
import com.manypost.platform.entity.PlatformTokenEntity;
import com.manypost.platform.repository.PlatformTokenRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class PlatformTokenService {

    private static final Logger log = LoggerFactory.getLogger(PlatformTokenService.class);
    private static final String GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final Duration EXPIRY_BUFFER = Duration.ofMinutes(2);

    private final PlatformTokenRepository tokenRepository;
    private final TokenCryptoService cryptoService;
    private final AppProperties props;
    private final Clock clock;
    private final RestClient oauthRestClient;

    @Autowired
    public PlatformTokenService(
            PlatformTokenRepository tokenRepository,
            TokenCryptoService cryptoService,
            AppProperties props,
            Clock clock,
            RestClient.Builder restClientBuilder
    ) {
        this(tokenRepository, cryptoService, props, clock, buildClient(restClientBuilder));
    }

    PlatformTokenService(
            PlatformTokenRepository tokenRepository,
            TokenCryptoService cryptoService,
            AppProperties props,
            Clock clock,
            RestClient oauthRestClient
    ) {
        this.tokenRepository = tokenRepository;
        this.cryptoService = cryptoService;
        this.props = props;
        this.clock = clock;
        this.oauthRestClient = oauthRestClient;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return builder.requestFactory(factory).build();
    }

    @Transactional
    public void saveToken(
            Platform platform,
            String accessToken,
            String refreshToken,
            Instant expiresAt,
            Map<String, String> extra
    ) {
        PlatformTokenEntity entity = tokenRepository.findById(platform.name())
                .orElseGet(() -> {
                    PlatformTokenEntity created = new PlatformTokenEntity();
                    created.setPlatform(platform.name());
                    return created;
                });

        if (StringUtils.hasText(accessToken)) {
            entity.setAccessToken(cryptoService.encrypt(accessToken.trim()));
        }
        if (StringUtils.hasText(refreshToken)) {
            entity.setRefreshToken(cryptoService.encrypt(refreshToken.trim()));
        }
        if (expiresAt != null) {
            entity.setExpiresAt(expiresAt);
        }
        if (extra != null && !extra.isEmpty()) {
            Map<String, String> merged = entity.getExtra() != null ? new HashMap<>(entity.getExtra()) : new HashMap<>();
            merged.putAll(extra);
            entity.setExtra(merged);
        }
        entity.setUpdatedAt(clock.instant());
        tokenRepository.save(entity);
    }

    @Transactional(readOnly = true)
    public Optional<PlatformTokenEntity> findStoredToken(Platform platform) {
        return tokenRepository.findById(platform.name());
    }

    @Transactional
    public String getYouTubeAccessToken() {
        PlatformTokenEntity entity = tokenRepository.findById(Platform.YOUTUBE.name())
                .orElseThrow(() -> new IllegalStateException("YouTube account is not connected yet"));

        Instant now = clock.instant();
        String existingAccess = decryptOrNull(entity.getAccessToken());
        if (StringUtils.hasText(existingAccess)
                && (entity.getExpiresAt() == null || entity.getExpiresAt().isAfter(now.plus(EXPIRY_BUFFER)))) {
            return existingAccess;
        }

        String refreshToken = decryptOrNull(entity.getRefreshToken());
        if (!StringUtils.hasText(refreshToken)) {
            throw new IllegalStateException("YouTube access token expired and no refresh token is stored");
        }

        AppProperties.Google google = props.google();
        if (google == null || !StringUtils.hasText(google.clientId()) || !StringUtils.hasText(google.clientSecret())) {
            throw new IllegalStateException("GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET are required to refresh YouTube token");
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", google.clientId().trim());
        form.add("client_secret", google.clientSecret().trim());
        form.add("refresh_token", refreshToken);
        form.add("grant_type", "refresh_token");

        try {
            GoogleTokenResponse response = oauthRestClient.post()
                    .uri(GOOGLE_TOKEN_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(GoogleTokenResponse.class);
            if (response == null || !StringUtils.hasText(response.accessToken())) {
                throw new IllegalStateException("Google OAuth refresh returned empty access_token");
            }
            Instant newExpiry = now.plusSeconds(response.expiresIn() > 0 ? response.expiresIn() : 3600L);
            entity.setAccessToken(cryptoService.encrypt(response.accessToken().trim()));
            entity.setExpiresAt(newExpiry);
            entity.setUpdatedAt(now);
            tokenRepository.save(entity);
            return response.accessToken().trim();
        } catch (RestClientException ex) {
            log.warn("YouTube token refresh failed cleanly: {}", ex.getClass().getSimpleName());
            throw new IllegalStateException("Failed to refresh YouTube OAuth token", ex);
        }
    }

    @Transactional(readOnly = true)
    public String getMetaUserToken() {
        Optional<PlatformTokenEntity> stored = tokenRepository.findById(Platform.INSTAGRAM.name());
        if (stored.isPresent()) {
            String decrypted = decryptOrNull(stored.get().getAccessToken());
            if (StringUtils.hasText(decrypted)) {
                return decrypted;
            }
        }
        AppProperties.Meta meta = props.meta();
        if (meta != null && StringUtils.hasText(meta.longLivedToken())) {
            return meta.longLivedToken().trim();
        }
        throw new IllegalStateException("META_LONG_LIVED_TOKEN is not configured");
    }

    public String getMetaIgUserId() {
        AppProperties.Meta meta = props.meta();
        if (meta != null && StringUtils.hasText(meta.igUserId())) {
            return meta.igUserId().trim();
        }
        throw new IllegalStateException("META_IG_USER_ID is not configured");
    }

    public String getMetaPageId() {
        AppProperties.Meta meta = props.meta();
        if (meta != null && StringUtils.hasText(meta.pageId())) {
            return meta.pageId().trim();
        }
        throw new IllegalStateException("META_PAGE_ID is not configured");
    }

    private String decryptOrNull(String encrypted) {
        return StringUtils.hasText(encrypted) ? cryptoService.decrypt(encrypted) : null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GoogleTokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") long expiresIn
    ) {}
}
