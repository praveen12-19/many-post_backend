package com.manypost.stats.dto;

import com.manypost.common.domain.Platform;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record StatsSummaryResponse(
        int days,
        long totalViews,
        long totalLikes,
        long totalComments,
        int totalPublishedPosts,
        List<PlatformSummary> platforms,
        List<TopPostItem> topPosts,
        List<FollowerTrendPoint> followerTrend
) {
    public record PlatformSummary(
            Platform platform,
            int publishedPosts,
            long views,
            long likes,
            long comments,
            Long followers,
            Long followerDelta
    ) {}

    public record TopPostItem(
            UUID postId,
            UUID videoId,
            String title,
            Platform platform,
            String postUrl,
            long views,
            long likes,
            long comments,
            Instant publishedAt
    ) {}

    public record FollowerTrendPoint(
            LocalDate snapshotDate,
            Platform platform,
            long followers
    ) {}
}
