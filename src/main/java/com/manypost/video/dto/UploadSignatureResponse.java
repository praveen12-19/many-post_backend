package com.manypost.video.dto;

public record UploadSignatureResponse(
        String provider,
        String cloudName,
        String apiKey,
        Long timestamp,
        String signature,
        String folder,
        String publicId,
        String uploadUrl
) {}
