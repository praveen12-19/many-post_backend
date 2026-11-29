package com.manypost.settings.dto;

import com.manypost.common.domain.CaptionLanguage;
import com.manypost.common.domain.Platform;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

public record UpdateSettingsRequest(
        @Min(value = 1, message = "postsPerDay must be between 1 and 6")
        @Max(value = 6, message = "postsPerDay must be between 1 and 6")
        int postsPerDay,

        @NotEmpty(message = "postTimes cannot be empty")
        List<@NotBlank(message = "Post time cannot be blank") String> postTimes,

        boolean paused,
        String brandHandle,

        @NotNull(message = "captionLanguage is required")
        CaptionLanguage captionLanguage,

        @NotNull(message = "categories must not be null")
        List<String> categories,

        @NotEmpty(message = "genders must contain at least one value")
        List<@NotBlank(message = "Gender cannot be blank") String> genders,

        @NotNull(message = "imageSecond is required")
        @DecimalMin(value = "0.0", message = "imageSecond must be >= 0")
        @DecimalMax(value = "90.0", message = "imageSecond must be <= 90")
        BigDecimal imageSecond,

        boolean autoPublish,

        @NotNull(message = "platformsEnabled must not be null")
        List<Platform> platformsEnabled,

        @NotBlank(message = "reportTime is required")
        String reportTime,

        @Min(value = 0, message = "lowQueueThreshold must be >= 0")
        int lowQueueThreshold
) {}
