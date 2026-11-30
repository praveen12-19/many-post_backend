package com.manypost.video.service;

import com.manypost.common.domain.VideoStatus;
import com.manypost.common.exception.ValidationException;
import com.manypost.storage.DirectUploadParams;
import com.manypost.storage.StorageLimits;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.video.dto.RegisterVideoRequest;
import com.manypost.video.dto.UploadSignatureRequest;
import com.manypost.video.dto.UploadSignatureResponse;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class VideoService {

    public static final String VIDEOS_FOLDER = "videos";

    private final VideoRepository videoRepository;
    private final StorageService storageService;
    private final Clock clock;

    public VideoService(VideoRepository videoRepository, StorageService storageService, Clock clock) {
        this.videoRepository = videoRepository;
        this.storageService = storageService;
        this.clock = clock;
    }

    public UploadSignatureResponse createUploadSignature(UploadSignatureRequest request) {
        Long fileSize = request != null ? request.fileSizeBytes() : null;
        String contentType = request != null ? request.contentType() : null;
        StorageLimits.validateVideoUploadRequest(fileSize, contentType);

        String publicId = UUID.randomUUID().toString();
        DirectUploadParams params = storageService.createDirectUploadParams(VIDEOS_FOLDER, publicId, contentType);
        return new UploadSignatureResponse(
                params.provider(),
                params.cloudName(),
                params.apiKey(),
                params.timestamp(),
                params.signature(),
                params.folder(),
                params.publicId(),
                params.uploadUrl()
        );
    }

    @Transactional
    public VideoResponse registerVideo(RegisterVideoRequest request) {
        if (request.fileSizeBytes() != null) {
            StorageLimits.validateFileSize(request.fileSizeBytes(), StorageResourceType.VIDEO);
        }

        String storageKey = request.storageKey().trim();
        if (!storageKey.startsWith(VIDEOS_FOLDER + "/")) {
            throw new ValidationException("storageKey must be inside the videos/ folder");
        }

        String publicUrl = StringUtils.hasText(request.publicUrl())
                ? request.publicUrl().trim()
                : storageService.getPublicUrl(storageKey, StorageResourceType.VIDEO);

        VideoEntity entity = new VideoEntity();
        entity.setId(UUID.randomUUID());
        entity.setStorageKey(storageKey);
        entity.setPublicUrl(publicUrl);
        entity.setAffiliateLink(request.affiliateLink().trim());
        entity.setNote(StringUtils.hasText(request.note()) ? request.note().trim() : null);
        entity.setStatus(VideoStatus.UPLOADED);
        entity.setCreatedAt(clock.instant());

        VideoEntity saved = videoRepository.save(entity);
        return toResponse(saved);
    }

    private VideoResponse toResponse(VideoEntity entity) {
        return new VideoResponse(
                entity.getId(),
                entity.getStorageKey(),
                entity.getPublicUrl(),
                entity.getAffiliateLink(),
                entity.getNote(),
                entity.getProductName(),
                entity.getCategory(),
                entity.getGender(),
                entity.getDescription(),
                entity.getImageKey(),
                entity.getImageUrl(),
                entity.getImageSecond(),
                entity.getDurationSec(),
                entity.getStatus(),
                entity.getQueuePosition(),
                entity.getCreatedAt(),
                entity.getApprovedAt(),
                entity.getPostedAt()
        );
    }
}
