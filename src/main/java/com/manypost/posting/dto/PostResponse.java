package com.manypost.posting.dto;

import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import java.time.Instant;
import java.util.UUID;

public record PostResponse(
        UUID id,
        UUID videoId,
        Platform platform,
        String title,
        String caption,
        String platformPostId,
        String postUrl,
        PostStatus status,
        int attempts,
        String errorMessage,
        Instant publishedAt
) {}
