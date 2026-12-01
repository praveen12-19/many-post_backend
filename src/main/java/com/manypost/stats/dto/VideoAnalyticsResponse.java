package com.manypost.stats.dto;

import com.manypost.common.domain.Platform;
import com.manypost.common.domain.VideoStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record VideoAnalyticsResponse(
        UUID videoId,
        String productName,
        String storageKey,
        String publicUrl,
        VideoStatus videoStatus,
        long totalViews,
        long totalLikes,
        long totalComments,
        List<PlatformAnalytics> platforms
) {
    public record PlatformAnalytics(
            Platform platform,
            UUID postId,
            String postStatus,
            String postUrl,
            Instant publishedAt,
            String errorMessage,
            long views,
            long likes,
            long comments,
            long shares,
            long saves,
            Integer subscribersGained,
            Instant lastCollectedAt,
            List<StatPoint> history
    ) {}

    public record StatPoint(
            Instant collectedAt,
            long views,
            long likes,
            long comments
    ) {}
}
