package com.manypost.stats.dto;

import com.manypost.common.domain.Platform;
import java.util.List;
import java.util.UUID;

public record VideoStatsOverview(
        UUID videoId,
        long totalViews,
        long totalLikes,
        long totalComments,
        List<PlatformQuickStat> platforms
) {
    public record PlatformQuickStat(
            Platform platform,
            String postStatus,
            long views,
            long likes,
            long comments
    ) {}
}
