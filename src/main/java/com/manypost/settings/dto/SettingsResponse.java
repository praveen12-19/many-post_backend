package com.manypost.settings.dto;

import com.manypost.common.domain.CaptionLanguage;
import com.manypost.common.domain.Platform;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record SettingsResponse(
        int postsPerDay,
        List<String> postTimes,
        Integer todayOverride,
        LocalDate todayOverrideDate,
        boolean paused,
        String brandHandle,
        CaptionLanguage captionLanguage,
        List<String> categories,
        List<String> genders,
        BigDecimal imageSecond,
        boolean autoPublish,
        List<Platform> platformsEnabled,
        String reportTime,
        int lowQueueThreshold
) {}
