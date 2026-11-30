package com.manypost.storage;

public record DirectUploadParams(
        String provider,
        String cloudName,
        String apiKey,
        Long timestamp,
        String signature,
        String folder,
        String publicId,
        String uploadUrl
) {}
