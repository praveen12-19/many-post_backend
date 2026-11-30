package com.manypost.video.dto;

import jakarta.validation.constraints.NotBlank;

public record RegisterVideoRequest(
        @NotBlank(message = "storageKey is required")
        String storageKey,

        String publicUrl,

        @NotBlank(message = "affiliateLink is required")
        String affiliateLink,

        String note,

        Long fileSizeBytes
) {}
