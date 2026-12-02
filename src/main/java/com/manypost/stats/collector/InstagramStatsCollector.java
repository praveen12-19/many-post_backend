package com.manypost.stats.collector;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.manypost.common.domain.Platform;
import com.manypost.platform.service.PlatformTokenService;
import com.manypost.stats.entity.PostEntity;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Service
public class InstagramStatsCollector implements PlatformStatsCollector {

    private static final String GRAPH_BASE = "https://graph.facebook.com/v21.0";

    private final PlatformTokenService tokenService;
    private final RestClient restClient;

    @Autowired
    public InstagramStatsCollector(PlatformTokenService tokenService, RestClient.Builder restClientBuilder) {
        this(tokenService, buildClient(restClientBuilder));
    }

    InstagramStatsCollector(PlatformTokenService tokenService, RestClient restClient) {
        this.tokenService = tokenService;
        this.restClient = restClient;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return builder.requestFactory(factory).build();
    }

    @Override
    public Platform platform() {
        return Platform.INSTAGRAM;
    }

    @Override
    public CollectedPostStats fetchPostStats(PostEntity post) {
        if (!StringUtils.hasText(post.getPlatformPostId())) {
            throw new IllegalStateException("Missing Instagram media ID for post " + post.getId());
        }
        String token = tokenService.getMetaUserToken();
        String mediaId = post.getPlatformPostId().trim();

        IgMediaResponse media = restClient.get()
                .uri(URI.create(GRAPH_BASE + "/" + mediaId + "?fields=like_count,comments_count&access_token=" + token))
                .retrieve()
                .body(IgMediaResponse.class);

        long likes = media != null && media.likeCount() != null ? media.likeCount() : 0L;
        long comments = media != null && media.commentsCount() != null ? media.commentsCount() : 0L;
        long views = 0L;
        long shares = 0L;
        long saves = 0L;

        try {
            IgInsightsResponse insights = fetchInsights(mediaId, "plays,saved,shares", token);
            if (insights == null || insights.data() == null || insights.data().isEmpty()) {
                insights = fetchInsights(mediaId, "views,saved,shares", token);
            }
            if (insights != null && insights.data() != null) {
                for (InsightItem item : insights.data()) {
                    long val = extractFirstValue(item);
                    switch (item.name() == null ? "" : item.name()) {
                        case "plays", "views", "video_views" -> views = Math.max(views, val);
                        case "saved" -> saves = val;
                        case "shares" -> shares = val;
                        default -> { }
                    }
                }
            }
        } catch (Exception firstEx) {
            try {
                IgInsightsResponse fallbackInsights = fetchInsights(mediaId, "views,saved,shares", token);
                if (fallbackInsights != null && fallbackInsights.data() != null) {
                    for (InsightItem item : fallbackInsights.data()) {
                        long val = extractFirstValue(item);
                        switch (item.name() == null ? "" : item.name()) {
                            case "plays", "views", "video_views" -> views = Math.max(views, val);
                            case "saved" -> saves = val;
                            case "shares" -> shares = val;
                            default -> { }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Very new reels (< 15 min) or insights restrictions should still keep like/comment counts.
            }
        }

        return new CollectedPostStats(views, likes, comments, shares, saves, null);
    }

    private IgInsightsResponse fetchInsights(String mediaId, String metrics, String token) {
        return restClient.get()
                .uri(URI.create(GRAPH_BASE + "/" + mediaId
                        + "/insights?metric=" + metrics + "&access_token=" + token))
                .retrieve()
                .body(IgInsightsResponse.class);
    }

    @Override
    public Long fetchFollowerCount() {
        String token = tokenService.getMetaUserToken();
        String igUserId = tokenService.getMetaIgUserId();
        IgProfileResponse profile = restClient.get()
                .uri(URI.create(GRAPH_BASE + "/" + igUserId + "?fields=followers_count&access_token=" + token))
                .retrieve()
                .body(IgProfileResponse.class);
        return profile != null ? profile.followersCount() : null;
    }

    private long extractFirstValue(InsightItem item) {
        if (item.values() == null || item.values().isEmpty() || item.values().getFirst().value() == null) {
            return 0L;
        }
        return item.values().getFirst().value();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IgMediaResponse(
            @JsonProperty("like_count") Long likeCount,
            @JsonProperty("comments_count") Long commentsCount
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IgInsightsResponse(List<InsightItem> data) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InsightItem(String name, List<InsightValue> values) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InsightValue(Long value) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IgProfileResponse(@JsonProperty("followers_count") Long followersCount) {}
}
