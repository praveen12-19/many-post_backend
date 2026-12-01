package com.manypost.platform.dto;

import com.manypost.common.domain.Platform;
import java.time.Instant;

public record PlatformStatusResponse(
        Platform platform,
        boolean connected,
        String accountLabel,
        Instant expiresAt,
        String detail
) {}
