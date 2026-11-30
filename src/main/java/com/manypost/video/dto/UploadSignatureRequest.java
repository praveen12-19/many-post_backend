package com.manypost.video.dto;

public record UploadSignatureRequest(
        String fileName,
        String contentType,
        Long fileSizeBytes
) {}
