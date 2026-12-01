package com.manypost.platform.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.Platform;
import com.manypost.common.exception.ValidationException;
import com.manypost.platform.dto.PlatformStatusResponse;
import com.manypost.platform.entity.PlatformTokenEntity;
import com.manypost.platform.repository.PlatformTokenRepository;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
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
public class PlatformConnectService {

    private static final Logger log = LoggerFactory.getLogger(PlatformConnectService.class);
    private static final String GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String YT_CHANNELS_URL = "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true";
    private static final String YT_SCOPES =
            "https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly";
    private static final Duration STATE_TTL = Duration.ofMinutes(10);

    private final PlatformTokenService tokenService;
    private final PlatformTokenRepository tokenRepository;
    private final AppProperties props;
    private final Clock clock;
    private final RestClient restClient;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, OAuthState> pendingStates = new ConcurrentHashMap<>();

    @Autowired
    public PlatformConnectService(
            PlatformTokenService tokenService,
            PlatformTokenRepository tokenRepository,
            AppProperties props,
            Clock clock,
            RestClient.Builder restClientBuilder
    ) {
        this(tokenService, tokenRepository, props, clock, buildClient(restClientBuilder));
    }

    PlatformConnectService(
            PlatformTokenService tokenService,
            PlatformTokenRepository tokenRepository,
            AppProperties props,
            Clock clock,
            RestClient restClient
    ) {
        this.tokenService = tokenService;
        this.tokenRepository = tokenRepository;
        this.props = props;
        this.clock = clock;
        this.restClient = restClient;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return builder.requestFactory(factory).build();
    }

    @Transactional(readOnly = true)
    public List<PlatformStatusResponse> listStatuses() {
        return List.of(
                buildYouTubeStatus(),
                buildInstagramStatus(),
                buildFacebookStatus()
        );
    }

    public String createYouTubeAuthorizationUrl(String frontendReturnBase) {
        AppProperties.Google google = requireGoogleConfig();
        cleanupExpiredStates();

        byte[] bytes = new byte[24];
        secureRandom.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String returnBase = sanitizeFrontendBase(frontendReturnBase);
        pendingStates.put(state, new OAuthState(clock.instant().plus(STATE_TTL), returnBase));

        return GOOGLE_AUTH_URL
                + "?client_id=" + encode(google.clientId().trim())
                + "&redirect_uri=" + encode(google.redirectUri().trim())
                + "&response_type=code"
                + "&scope=" + encode(YT_SCOPES)
                + "&access_type=offline"
                + "&prompt=consent"
                + "&include_granted_scopes=true"
                + "&state=" + encode(state);
    }

    @Transactional
    public String completeYouTubeCallback(String code, String state, String error) {
        OAuthState issued = StringUtils.hasText(state) ? pendingStates.remove(state.trim()) : null;
        String returnBase = issued != null ? issued.frontendBase() : defaultFrontendBase();

        if (issued == null || issued.expiresAt().isBefore(clock.instant())) {
            return returnBase + "/settings?youtube=error&reason=invalid_state";
        }
        if (StringUtils.hasText(error) || !StringUtils.hasText(code)) {
            return returnBase + "/settings?youtube=error&reason=access_denied";
        }

        try {
            AppProperties.Google google = requireGoogleConfig();
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("code", code.trim());
            form.add("client_id", google.clientId().trim());
            form.add("client_secret", google.clientSecret().trim());
            form.add("redirect_uri", google.redirectUri().trim());
            form.add("grant_type", "authorization_code");

            TokenExchangeResponse tokenResp = restClient.post()
                    .uri(GOOGLE_TOKEN_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TokenExchangeResponse.class);

            if (tokenResp == null || !StringUtils.hasText(tokenResp.accessToken())) {
                return returnBase + "/settings?youtube=error&reason=token_exchange_failed";
            }

            Instant expiresAt = clock.instant().plusSeconds(
                    tokenResp.expiresIn() > 0 ? tokenResp.expiresIn() : 3600L
            );
            String channelTitle = fetchChannelTitle(tokenResp.accessToken().trim());
            Map<String, String> extra = StringUtils.hasText(channelTitle)
                    ? Map.of("channelTitle", channelTitle)
                    : Map.of();

            tokenService.saveToken(
                    Platform.YOUTUBE,
                    tokenResp.accessToken().trim(),
                    tokenResp.refreshToken(),
                    expiresAt,
                    extra
            );
            return returnBase + "/settings?youtube=connected";
        } catch (Exception ex) {
            log.warn("YouTube OAuth callback failed cleanly: {}", ex.getClass().getSimpleName());
            return returnBase + "/settings?youtube=error&reason=oauth_failed";
        }
    }

    @Transactional
    public void disconnectYouTube() {
        tokenRepository.deleteById(Platform.YOUTUBE.name());
    }

    private PlatformStatusResponse buildYouTubeStatus() {
        Optional<PlatformTokenEntity> stored = tokenService.findStoredToken(Platform.YOUTUBE);
        if (stored.isPresent()) {
            PlatformTokenEntity entity = stored.get();
            boolean hasCred = StringUtils.hasText(entity.getRefreshToken()) || StringUtils.hasText(entity.getAccessToken());
            String label = entity.getExtra() != null ? entity.getExtra().get("channelTitle") : null;
            return new PlatformStatusResponse(
                    Platform.YOUTUBE,
                    hasCred,
                    StringUtils.hasText(label) ? label : (hasCred ? "Connected Channel" : null),
                    entity.getExpiresAt(),
                    hasCred ? "OAuth connected" : "Not connected"
            );
        }
        AppProperties.Google google = props.google();
        boolean oauthConfigured = google != null && StringUtils.hasText(google.clientId())
                && StringUtils.hasText(google.clientSecret()) && StringUtils.hasText(google.redirectUri());
        return new PlatformStatusResponse(
                Platform.YOUTUBE,
                false,
                null,
                null,
                oauthConfigured ? "Ready to connect" : "Google OAuth env vars missing"
        );
    }

    private PlatformStatusResponse buildInstagramStatus() {
        AppProperties.Meta meta = props.meta();
        boolean hasToken = meta != null && StringUtils.hasText(meta.longLivedToken());
        String igUserId = meta != null && StringUtils.hasText(meta.igUserId()) ? meta.igUserId().trim() : null;
        boolean connected = hasToken && igUserId != null;
        return new PlatformStatusResponse(
                Platform.INSTAGRAM,
                connected,
                igUserId != null ? "IG ID " + igUserId : null,
                null,
                connected ? "Meta Graph configured" : "Set META_LONG_LIVED_TOKEN and META_IG_USER_ID"
        );
    }

    private PlatformStatusResponse buildFacebookStatus() {
        AppProperties.Meta meta = props.meta();
        boolean hasToken = meta != null && StringUtils.hasText(meta.longLivedToken());
        String pageId = meta != null && StringUtils.hasText(meta.pageId()) ? meta.pageId().trim() : null;
        boolean connected = hasToken && pageId != null;
        return new PlatformStatusResponse(
                Platform.FACEBOOK,
                connected,
                pageId != null ? "Page " + pageId : null,
                null,
                connected ? "Meta Graph configured" : "Set META_LONG_LIVED_TOKEN and META_PAGE_ID"
        );
    }

    private String fetchChannelTitle(String accessToken) {
        try {
            YouTubeChannelsResponse resp = restClient.get()
                    .uri(URI.create(YT_CHANNELS_URL))
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(YouTubeChannelsResponse.class);
            if (resp != null && resp.items() != null && !resp.items().isEmpty()
                    && resp.items().getFirst().snippet() != null) {
                return resp.items().getFirst().snippet().title();
            }
        } catch (RestClientException ignored) {
            // Optional friendly label only.
        }
        return null;
    }

    private AppProperties.Google requireGoogleConfig() {
        AppProperties.Google google = props.google();
        if (google == null || !StringUtils.hasText(google.clientId())
                || !StringUtils.hasText(google.clientSecret())
                || !StringUtils.hasText(google.redirectUri())) {
            throw new ValidationException("GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET, and GOOGLE_REDIRECT_URI must be configured");
        }
        return google;
    }

    private String sanitizeFrontendBase(String requested) {
        if (StringUtils.hasText(requested)) {
            String trimmed = requested.trim().replaceAll("/+$", "");
            List<String> allowed = props.cors() != null && props.cors().allowedOrigins() != null
                    ? props.cors().allowedOrigins()
                    : List.of("http://localhost:5173");
            if (allowed.contains(trimmed)) {
                return trimmed;
            }
        }
        return defaultFrontendBase();
    }

    private String defaultFrontendBase() {
        if (props.cors() != null && props.cors().allowedOrigins() != null && !props.cors().allowedOrigins().isEmpty()) {
            for (String origin : props.cors().allowedOrigins()) {
                if (origin.contains("localhost")) {
                    return origin.replaceAll("/+$", "");
                }
            }
            return props.cors().allowedOrigins().getFirst().replaceAll("/+$", "");
        }
        return "http://localhost:5173";
    }

    private void cleanupExpiredStates() {
        Instant now = clock.instant();
        pendingStates.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private record OAuthState(Instant expiresAt, String frontendBase) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TokenExchangeResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("refresh_token") String refreshToken,
            @JsonProperty("expires_in") long expiresIn
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeChannelsResponse(List<YouTubeChannelItem> items) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeChannelItem(YouTubeChannelSnippet snippet) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeChannelSnippet(String title) {}
}
