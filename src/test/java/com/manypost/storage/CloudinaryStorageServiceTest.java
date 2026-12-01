package com.manypost.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.manypost.common.config.AppProperties;
import com.manypost.common.exception.ValidationException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CloudinaryStorageServiceTest {

    private Cloudinary cloudinary;
    private CloudinaryStorageService service;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties(
                "Asia/Kolkata",
                null,
                null,
                null,
                new AppProperties.Storage(
                        "cloudinary",
                        2,
                        new AppProperties.Storage.Cloudinary("demo-cloud", "demo-key", "super-secret-value"),
                        null
                ),
                null,
                null,
                null
        );
        cloudinary = new Cloudinary(ObjectUtils.asMap(
                "cloud_name", "demo-cloud",
                "api_key", "demo-key",
                "api_secret", "super-secret-value",
                "secure", true,
                "analytics", false
        ));
        Clock fixedClock = Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneId.of("UTC"));
        service = new CloudinaryStorageService(cloudinary, props, fixedClock);
    }

    @Test
    void createDirectUploadParams_returnsValidSignedParamsWithoutExposingSecret() {
        DirectUploadParams params = service.createDirectUploadParams("videos", "abc-123", "video/mp4");

        assertEquals("cloudinary", params.provider());
        assertEquals("demo-cloud", params.cloudName());
        assertEquals("demo-key", params.apiKey());
        assertEquals(Instant.parse("2026-11-30T10:00:00Z").getEpochSecond(), params.timestamp());
        assertEquals("videos", params.folder());
        assertEquals("abc-123", params.publicId());
        assertEquals("https://api.cloudinary.com/v1_1/demo-cloud/video/upload", params.uploadUrl());
        assertFalse(params.signature().isBlank());
        assertFalse(params.signature().contains("super-secret-value"));
    }

    @Test
    void getPublicUrl_forVideo_returnsPlainMp4UrlWithNoTransformations() {
        String url = service.getPublicUrl("videos/abc-123", StorageResourceType.VIDEO);

        assertEquals("https://res.cloudinary.com/demo-cloud/video/upload/videos/abc-123.mp4", url);
        assertFalse(url.contains("/c_"));
        assertFalse(url.contains("/q_"));
        assertFalse(url.contains("/f_"));
    }

    @Test
    void storageLimits_enforcesFreePlanVideoAndImageMaxBytes() {
        StorageLimits.validateFileSize(StorageLimits.MAX_VIDEO_BYTES, StorageResourceType.VIDEO);
        StorageLimits.validateFileSize(StorageLimits.MAX_IMAGE_BYTES, StorageResourceType.IMAGE);

        ValidationException videoEx = assertThrows(ValidationException.class, () ->
                StorageLimits.validateFileSize(StorageLimits.MAX_VIDEO_BYTES + 1, StorageResourceType.VIDEO));
        assertTrue(videoEx.getMessage().contains("100 MB"));

        ValidationException imageEx = assertThrows(ValidationException.class, () ->
                StorageLimits.validateFileSize(StorageLimits.MAX_IMAGE_BYTES + 1, StorageResourceType.IMAGE));
        assertTrue(imageEx.getMessage().contains("10 MB"));
    }
}
