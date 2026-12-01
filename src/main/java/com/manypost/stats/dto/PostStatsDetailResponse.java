package com.manypost.stats.dto;

import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PostStatsDetailResponse(
        UUID postId,
        UUID videoId,
        Platform platform,
        String title,
        String postUrl,
        PostStatus status,
        Instant publishedAt,
        long views,
        long likes,
        long comments,
        long shares,
        long saves,
        List<VideoAnalyticsResponse.StatPoint> history
) {}
