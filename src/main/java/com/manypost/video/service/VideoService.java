package com.manypost.video.service;

import com.manypost.common.domain.VideoStatus;
import com.manypost.common.dto.PageResponse;
import com.manypost.common.exception.NotFoundException;
import com.manypost.common.exception.ValidationException;
import com.manypost.scheduler.entity.PostRunEntity;
import com.manypost.scheduler.repository.PostRunRepository;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.storage.DirectUploadParams;
import com.manypost.storage.StorageLimits;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.dto.RegisterVideoRequest;
import com.manypost.video.dto.UploadSignatureRequest;
import com.manypost.video.dto.UploadSignatureResponse;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class VideoService {

    public static final String VIDEOS_FOLDER = "videos";
    private static final Logger log = LoggerFactory.getLogger(VideoService.class);

    private final VideoRepository videoRepository;
    private final StorageService storageService;
    private final Clock clock;
    private final PostRepository postRepository;
    private final PostStatRepository postStatRepository;
    private final PostRunRepository postRunRepository;
    private final SettingsService settingsService;
    private final Notifier notifier;
    private final Executor storageCleanupExecutor;

    public VideoService(VideoRepository videoRepository, StorageService storageService, Clock clock) {
        this(videoRepository, storageService, clock, null, null, null, null, null, Runnable::run);
    }

    public VideoService(
            VideoRepository videoRepository,
            StorageService storageService,
            Clock clock,
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            PostRunRepository postRunRepository) {
        this(videoRepository, storageService, clock, postRepository, postStatRepository, postRunRepository, null, null,
                Runnable::run);
    }

    @Autowired
    public VideoService(
            VideoRepository videoRepository,
            StorageService storageService,
            Clock clock,
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            PostRunRepository postRunRepository,
            SettingsService settingsService,
            Notifier notifier) {
        this(videoRepository, storageService, clock, postRepository, postStatRepository, postRunRepository,
                settingsService, notifier, CompletableFuture::runAsync);
    }

    VideoService(
            VideoRepository videoRepository,
            StorageService storageService,
            Clock clock,
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            PostRunRepository postRunRepository,
            SettingsService settingsService,
            Notifier notifier,
            Executor storageCleanupExecutor) {
        this.videoRepository = videoRepository;
        this.storageService = storageService;
        this.clock = clock;
        this.postRepository = postRepository;
        this.postStatRepository = postStatRepository;
        this.postRunRepository = postRunRepository;
        this.settingsService = settingsService;
        this.notifier = notifier;
        this.storageCleanupExecutor = storageCleanupExecutor != null ? storageCleanupExecutor : Runnable::run;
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
                params.uploadUrl());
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
        entity.setAffiliateLink(StringUtils.hasText(request.affiliateLink()) ? request.affiliateLink().trim() : "");
        entity.setNote(StringUtils.hasText(request.note()) ? request.note().trim() : null);
        entity.setStatus(VideoStatus.UPLOADED);
        entity.setCreatedAt(clock.instant());

        VideoEntity saved = videoRepository.save(entity);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<VideoResponse> listVideos(VideoStatus status, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(100, size));
        PageRequest pageable = PageRequest.of(safePage, safeSize);

        Page<VideoEntity> result;
        if (status == VideoStatus.APPROVED) {
            result = videoRepository.findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED, pageable);
        } else if (status != null) {
            result = videoRepository.findByStatusOrderByCreatedAtDesc(status, pageable);
        } else {
            result = videoRepository.findAllByOrderByCreatedAtDesc(pageable);
        }

        return PageResponse.from(result.map(this::toResponse));
    }

    @Transactional(readOnly = true)
    public VideoResponse getVideo(UUID id) {
        VideoEntity entity = videoRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Video not found: " + id));
        return toResponse(entity);
    }

    @Transactional
    public VideoResponse skipVideo(UUID id) {
        VideoEntity entity = videoRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Video not found: " + id));
        if (entity.getStatus() != VideoStatus.APPROVED) {
            throw new ValidationException("Only APPROVED queued videos can be skipped");
        }
        entity.setStatus(VideoStatus.SKIPPED);
        entity.setQueuePosition(null);
        VideoEntity saved = videoRepository.save(entity);
        compactQueuePositions();
        checkLowQueueAlert();
        return toResponse(saved);
    }

    @Transactional
    public List<VideoResponse> reorderQueue(List<UUID> orderedIds) {
        if (orderedIds == null || orderedIds.isEmpty()) {
            throw new ValidationException("orderedIds cannot be empty");
        }
        Set<UUID> uniqueIds = new HashSet<>(orderedIds);
        if (uniqueIds.size() != orderedIds.size()) {
            throw new ValidationException("orderedIds contains duplicate entries");
        }

        List<VideoEntity> approved = videoRepository
                .findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        Map<UUID, VideoEntity> approvedMap = approved.stream()
                .collect(Collectors.toMap(VideoEntity::getId, Function.identity()));

        if (orderedIds.size() != approvedMap.size() || !approvedMap.keySet().equals(uniqueIds)) {
            throw new ValidationException("orderedIds must match all APPROVED videos currently in the queue");
        }

        for (int i = 0; i < orderedIds.size(); i++) {
            VideoEntity video = approvedMap.get(orderedIds.get(i));
            video.setQueuePosition(i + 1);
            videoRepository.save(video);
        }

        return orderedIds.stream()
                .map(approvedMap::get)
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public void deleteVideo(UUID id) {
        VideoEntity entity = videoRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Video not found: " + id));

        boolean wasQueued = entity.getStatus() == VideoStatus.APPROVED;
        String videoKeyToDelete = (entity.getVideoDeletedAt() == null && StringUtils.hasText(entity.getStorageKey()))
                ? entity.getStorageKey()
                : null;
        List<String> imageKeysToDelete = collectImageKeysToDelete(entity);

        if (postRepository != null) {
            List<PostEntity> linkedPosts = postRepository.findByVideoId(id);
            if (!linkedPosts.isEmpty()) {
                if (postStatRepository != null) {
                    List<UUID> postIds = linkedPosts.stream().map(PostEntity::getId).toList();
                    postStatRepository.deleteByPostIdIn(postIds);
                }
                postRepository.deleteByVideoId(id);
            }
        }
        if (postRunRepository != null) {
            List<PostRunEntity> linkedRuns = postRunRepository.findByVideoId(id);
            for (PostRunEntity run : linkedRuns) {
                run.setVideoId(null);
            }
            if (!linkedRuns.isEmpty()) {
                postRunRepository.saveAll(linkedRuns);
            }
        }

        videoRepository.delete(entity);
        if (wasQueued) {
            compactQueuePositions();
            checkLowQueueAlert();
        }

        if (videoKeyToDelete != null || !imageKeysToDelete.isEmpty()) {
            storageCleanupExecutor.execute(() -> cleanupStorageAssets(videoKeyToDelete, imageKeysToDelete));
        }
    }

    private List<String> collectImageKeysToDelete(VideoEntity entity) {
        Set<String> keys = new HashSet<>();
        if (StringUtils.hasText(entity.getImageKey())) {
            keys.add(entity.getImageKey());
        }
        if (entity.getCandidateImages() != null) {
            for (CandidateImage candidate : entity.getCandidateImages()) {
                if (candidate != null && StringUtils.hasText(candidate.storageKey())) {
                    keys.add(candidate.storageKey());
                }
            }
        }
        return new ArrayList<>(keys);
    }

    private void cleanupStorageAssets(String videoKey, List<String> imageKeys) {
        if (videoKey != null) {
            try {
                storageService.delete(videoKey, StorageResourceType.VIDEO, true);
            } catch (Exception ex) {
                log.warn("Async video storage cleanup failed for {}: {}", videoKey, ex.getMessage());
            }
        }
        for (String imgKey : imageKeys) {
            try {
                storageService.delete(imgKey, StorageResourceType.IMAGE, true);
            } catch (Exception ex) {
                log.warn("Async image storage cleanup failed for {}: {}", imgKey, ex.getMessage());
            }
        }
    }

    private void checkLowQueueAlert() {
        if (settingsService == null || notifier == null) {
            return;
        }
        try {
            SettingsEntity settings = settingsService.getEntity();
            long remaining = videoRepository.countByStatus(VideoStatus.APPROVED);
            if (remaining <= settings.getLowQueueThreshold()) {
                notifier.sendAlert("Low queue alert: only " + remaining + " approved video(s) left in queue.");
            }
        } catch (Exception ignored) {
            // Best-effort stock alert.
        }
    }

    private void compactQueuePositions() {
        List<VideoEntity> remaining = videoRepository
                .findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        for (int i = 0; i < remaining.size(); i++) {
            VideoEntity item = remaining.get(i);
            int expected = i + 1;
            if (!Integer.valueOf(expected).equals(item.getQueuePosition())) {
                item.setQueuePosition(expected);
                videoRepository.save(item);
            }
        }
    }

    public VideoResponse toResponse(VideoEntity entity) {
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
                entity.isNeedsReview(),
                entity.getErrorMessage(),
                entity.getCandidateImages(),
                entity.getIgCaption(),
                entity.getFbCaption(),
                entity.getYtTitle(),
                entity.getYtDescription(),
                entity.getYtTags(),
                entity.getCreatedAt(),
                entity.getApprovedAt(),
                entity.getPostedAt()
        );
    }
}
