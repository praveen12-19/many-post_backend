package com.manypost.stats.collector;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.manypost.common.domain.Platform;
import com.manypost.platform.service.PlatformTokenService;
import com.manypost.stats.entity.PostEntity;
import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Service
public class FacebookStatsCollector implements PlatformStatsCollector {

    private static final String GRAPH_BASE = "https://graph.facebook.com/v21.0";

    private final PlatformTokenService tokenService;
    private final RestClient restClient;

    @Autowired
    public FacebookStatsCollector(PlatformTokenService tokenService, RestClient.Builder restClientBuilder) {
        this(tokenService, buildClient(restClientBuilder));
    }

    FacebookStatsCollector(PlatformTokenService tokenService, RestClient restClient) {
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
        return Platform.FACEBOOK;
    }

    @Override
    public CollectedPostStats fetchPostStats(PostEntity post) {
        if (!StringUtils.hasText(post.getPlatformPostId())) {
            throw new IllegalStateException("Missing Facebook video ID for post " + post.getId());
        }
        String pageToken = resolvePageToken(tokenService.getMetaPageId(), tokenService.getMetaUserToken());
        String videoId = post.getPlatformPostId().trim();

        FbVideoStatsResponse resp = restClient.get()
                .uri(URI.create(GRAPH_BASE + "/" + videoId
                        + "?fields=views,likes.summary(true),comments.summary(true)&access_token=" + pageToken))
                .retrieve()
                .body(FbVideoStatsResponse.class);

        long views = resp != null && resp.views() != null ? resp.views() : 0L;
        long likes = resp != null && resp.likes() != null && resp.likes().summary() != null
                && resp.likes().summary().totalCount() != null
                ? resp.likes().summary().totalCount()
                : 0L;
        long comments = resp != null && resp.comments() != null && resp.comments().summary() != null
                && resp.comments().summary().totalCount() != null
                ? resp.comments().summary().totalCount()
                : 0L;
        return new CollectedPostStats(views, likes, comments, 0L, 0L, null);
    }

    @Override
    public Long fetchFollowerCount() {
        String pageId = tokenService.getMetaPageId();
        String pageToken = resolvePageToken(pageId, tokenService.getMetaUserToken());
        FbPageResponse resp = restClient.get()
                .uri(URI.create(GRAPH_BASE + "/" + pageId + "?fields=followers_count&access_token=" + pageToken))
                .retrieve()
                .body(FbPageResponse.class);
        return resp != null ? resp.followersCount() : null;
    }

    private String resolvePageToken(String pageId, String userToken) {
        try {
            PageTokenResponse resp = restClient.get()
                    .uri(URI.create(GRAPH_BASE + "/" + pageId + "?fields=access_token&access_token=" + userToken))
                    .retrieve()
                    .body(PageTokenResponse.class);
            if (resp != null && StringUtils.hasText(resp.accessToken())) {
                return resp.accessToken();
            }
        } catch (Exception ignored) {
            // Fall back cleanly if caller provided a Page token directly.
        }
        return userToken;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageTokenResponse(@JsonProperty("access_token") String accessToken) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FbVideoStatsResponse(Long views, SummaryEdge likes, SummaryEdge comments) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SummaryEdge(Summary summary) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Summary(@JsonProperty("total_count") Long totalCount) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FbPageResponse(@JsonProperty("followers_count") Long followersCount) {}
}
