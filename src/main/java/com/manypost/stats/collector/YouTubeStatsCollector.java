package com.manypost.stats.collector;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
public class YouTubeStatsCollector implements PlatformStatsCollector {

    private static final String YT_VIDEO_STATS_URL =
            "https://www.googleapis.com/youtube/v3/videos?part=statistics&id=";
    private static final String YT_CHANNEL_STATS_URL =
            "https://www.googleapis.com/youtube/v3/channels?part=statistics&mine=true";

    private final PlatformTokenService tokenService;
    private final RestClient restClient;

    @Autowired
    public YouTubeStatsCollector(PlatformTokenService tokenService, RestClient.Builder restClientBuilder) {
        this(tokenService, buildClient(restClientBuilder));
    }

    YouTubeStatsCollector(PlatformTokenService tokenService, RestClient restClient) {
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
        return Platform.YOUTUBE;
    }

    @Override
    public CollectedPostStats fetchPostStats(PostEntity post) {
        if (!StringUtils.hasText(post.getPlatformPostId())) {
            throw new IllegalStateException("Missing YouTube video ID for post " + post.getId());
        }
        String accessToken = tokenService.getYouTubeAccessToken();
        YouTubeVideosResponse response = restClient.get()
                .uri(URI.create(YT_VIDEO_STATS_URL + post.getPlatformPostId().trim()))
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(YouTubeVideosResponse.class);

        if (response == null || response.items() == null || response.items().isEmpty()
                || response.items().getFirst().statistics() == null) {
            return new CollectedPostStats(0L, 0L, 0L, 0L, 0L, null);
        }
        VideoStatistics stats = response.items().getFirst().statistics();
        return new CollectedPostStats(
                parseLong(stats.viewCount()),
                parseLong(stats.likeCount()),
                parseLong(stats.commentCount()),
                0L,
                0L,
                null
        );
    }

    @Override
    public Long fetchFollowerCount() {
        String accessToken = tokenService.getYouTubeAccessToken();
        YouTubeChannelsResponse response = restClient.get()
                .uri(URI.create(YT_CHANNEL_STATS_URL))
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(YouTubeChannelsResponse.class);
        if (response == null || response.items() == null || response.items().isEmpty()
                || response.items().getFirst().statistics() == null) {
            return null;
        }
        String count = response.items().getFirst().statistics().subscriberCount();
        return StringUtils.hasText(count) ? parseLong(count) : null;
    }

    private long parseLong(String raw) {
        if (!StringUtils.hasText(raw)) {
            return 0L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeVideosResponse(List<YouTubeVideoItem> items) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeVideoItem(VideoStatistics statistics) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VideoStatistics(String viewCount, String likeCount, String commentCount) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeChannelsResponse(List<YouTubeChannelItem> items) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeChannelItem(ChannelStatistics statistics) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChannelStatistics(String subscriberCount) {}
}
