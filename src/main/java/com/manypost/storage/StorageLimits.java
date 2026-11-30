package com.manypost.storage;

import com.manypost.common.exception.ValidationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

public final class StorageLimits {

    public static final long MAX_VIDEO_BYTES = 100L * 1024L * 1024L; // 100 MB (Cloudinary free plan limit)
    public static final long MAX_IMAGE_BYTES = 10L * 1024L * 1024L;  // 10 MB (Cloudinary free plan limit)
    private static final Set<String> ALLOWED_VIDEO_CONTENT_TYPES = Set.of("video/mp4", "video/quicktime");

    private StorageLimits() {}

    public static void validateFileSize(long sizeBytes, StorageResourceType resourceType) {
        if (sizeBytes <= 0) {
            throw new ValidationException("File size must be greater than 0 bytes");
        }
        long limit = resourceType == StorageResourceType.VIDEO ? MAX_VIDEO_BYTES : MAX_IMAGE_BYTES;
        if (sizeBytes > limit) {
            String label = resourceType == StorageResourceType.VIDEO ? "Video" : "Image";
            long limitMb = limit / (1024L * 1024L);
            throw new ValidationException(label + " size exceeds the " + limitMb + " MB free plan limit");
        }
    }

    public static void validateFile(Path file, StorageResourceType resourceType) {
        try {
            long sizeBytes = Files.size(file);
            validateFileSize(sizeBytes, resourceType);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read file size for " + file, ex);
        }
    }

    public static void validateVideoUploadRequest(Long fileSizeBytes, String contentType) {
        if (fileSizeBytes != null) {
            validateFileSize(fileSizeBytes, StorageResourceType.VIDEO);
        }
        if (contentType != null && !contentType.isBlank()) {
            String normalized = contentType.trim().toLowerCase();
            if (!ALLOWED_VIDEO_CONTENT_TYPES.contains(normalized)) {
                throw new ValidationException("Unsupported video content type '" + contentType + "'. Allowed: video/mp4, video/quicktime");
            }
        }
    }
}
