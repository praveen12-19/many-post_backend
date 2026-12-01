package com.manypost.video.dto;

import com.manypost.common.domain.VideoStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record VideoResponse(
        UUID id,
        String storageKey,
        String publicUrl,
        String affiliateLink,
        String note,
        String productName,
        String category,
        String gender,
        String description,
        String imageKey,
        String imageUrl,
        BigDecimal imageSecond,
        BigDecimal durationSec,
        VideoStatus status,
        Integer queuePosition,
        boolean needsReview,
        String errorMessage,
        List<CandidateImage> candidateImages,
        String igCaption,
        String fbCaption,
        String ytTitle,
        String ytDescription,
        List<String> ytTags,
        Instant createdAt,
        Instant approvedAt,
        Instant postedAt
) {}
