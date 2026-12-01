package com.manypost.product.service;

import com.manypost.common.domain.VideoStatus;
import com.manypost.common.exception.NotFoundException;
import com.manypost.common.exception.ValidationException;
import com.manypost.media.FfmpegService;
import com.manypost.media.VideoProbeResult;
import com.manypost.product.dto.ApproveDraftRequest;
import com.manypost.product.dto.UpdateDraftRequest;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.storage.StorageUploadResult;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import com.manypost.video.service.VideoService;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class DraftService {

    private final VideoRepository videoRepository;
    private final VideoService videoService;
    private final SettingsService settingsService;
    private final StorageService storageService;
    private final FfmpegService ffmpegService;
    private final ProductDraftService productDraftService;
    private final Clock clock;

    public DraftService(
            VideoRepository videoRepository,
            VideoService videoService,
            SettingsService settingsService,
            StorageService storageService,
            FfmpegService ffmpegService,
            ProductDraftService productDraftService,
            Clock clock
    ) {
        this.videoRepository = videoRepository;
        this.videoService = videoService;
        this.settingsService = settingsService;
        this.storageService = storageService;
        this.ffmpegService = ffmpegService;
        this.productDraftService = productDraftService;
        this.clock = clock;
    }

    @Transactional
    public VideoResponse updateDraft(UUID id, UpdateDraftRequest request) {
        VideoEntity video = findVideo(id);
        if (video.getStatus() != VideoStatus.DRAFT) {
            throw new ValidationException("Only DRAFT videos can be edited");
        }

        video.setProductName(trimOrNull(request.productName()));
        video.setCategory(trimOrNull(request.category()));
        video.setGender(trimOrNull(request.gender()));
        video.setDescription(trimOrNull(request.description()));
        if (request.affiliateLink() != null) {
            video.setAffiliateLink(request.affiliateLink().trim());
        }
        video.setNote(trimOrNull(request.note()));
        if (request.igCaption() != null) {
            video.setIgCaption(trimOrNull(request.igCaption()));
        }
        if (request.fbCaption() != null) {
            video.setFbCaption(trimOrNull(request.fbCaption()));
        }
        if (request.ytTitle() != null) {
            video.setYtTitle(trimOrNull(request.ytTitle()));
        }
        if (request.ytDescription() != null) {
            video.setYtDescription(trimOrNull(request.ytDescription()));
        }

        if (request.imageSecond() != null) {
            selectCandidateImage(video, request.imageSecond().doubleValue());
        }

        SettingsEntity settings = settingsService.getEntity();
        video.setNeedsReview(productDraftService.computeNeedsReview(video, settings));
        return videoService.toResponse(videoRepository.save(video));
    }

    @Transactional
    public VideoResponse selectCandidateFrame(UUID id, int oneBasedIndex) {
        VideoEntity video = findVideo(id);
        if (video.getStatus() != VideoStatus.DRAFT) {
            throw new ValidationException("Only DRAFT videos can change candidate image");
        }
        List<CandidateImage> candidates = video.getCandidateImages();
        if (candidates == null || oneBasedIndex < 1 || oneBasedIndex > candidates.size()) {
            throw new ValidationException("Candidate image index out of range: " + oneBasedIndex);
        }
        CandidateImage chosen = candidates.get(oneBasedIndex - 1);
        video.setImageKey(chosen.storageKey());
        video.setImageUrl(chosen.imageUrl());
        video.setImageSecond(BigDecimal.valueOf(chosen.second()));
        return videoService.toResponse(videoRepository.save(video));
    }

    @Transactional
    public VideoResponse approveDraft(UUID id, ApproveDraftRequest request) {
        VideoEntity video = findVideo(id);
        if (video.getStatus() != VideoStatus.DRAFT) {
            throw new ValidationException("Only DRAFT videos can be approved");
        }

        if (request != null && request.imageSecond() != null) {
            selectCandidateImage(video, request.imageSecond().doubleValue());
        }

        promoteChosenImageToProducts(video);

        List<VideoEntity> existingQueue = videoRepository.findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        int nextPos = existingQueue.size() + 1;

        video.setStatus(VideoStatus.APPROVED);
        video.setApprovedAt(clock.instant());
        video.setQueuePosition(nextPos);
        video.setNeedsReview(false);
        return videoService.toResponse(videoRepository.save(video));
    }

    @Transactional
    public VideoResponse rejectDraft(UUID id) {
        VideoEntity video = findVideo(id);
        if (video.getStatus() != VideoStatus.DRAFT && video.getStatus() != VideoStatus.FAILED) {
            throw new ValidationException("Only DRAFT or FAILED videos can be rejected");
        }

        cleanupTemporaryFrames(video);
        if (video.getVideoDeletedAt() == null && StringUtils.hasText(video.getStorageKey())) {
            storageService.delete(video.getStorageKey(), StorageResourceType.VIDEO, true);
            video.setVideoDeletedAt(clock.instant());
        }

        video.setStatus(VideoStatus.REJECTED);
        video.setQueuePosition(null);
        return videoService.toResponse(videoRepository.save(video));
    }

    @Transactional
    public VideoResponse regenerateDraft(UUID id) {
        VideoEntity video = findVideo(id);
        if (video.getStatus() != VideoStatus.DRAFT && video.getStatus() != VideoStatus.FAILED) {
            throw new ValidationException("Only DRAFT or FAILED videos can be regenerated");
        }

        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("manypost-regen-" + id + "-");
            Path videoFile = tempDir.resolve("source.mp4");
            String source = StringUtils.hasText(video.getPublicUrl()) ? video.getPublicUrl() : video.getStorageKey();
            storageService.download(source, videoFile, StorageResourceType.VIDEO);

            double durationSec;
            if (video.getDurationSec() != null) {
                durationSec = video.getDurationSec().doubleValue();
            } else {
                VideoProbeResult probe = ffmpegService.probe(videoFile);
                video.setDurationSec(probe.durationSec());
                durationSec = probe.durationSec().doubleValue();
            }

            List<Path> contextFrames = ffmpegService.extractContextFrames(videoFile, durationSec, 5, tempDir);
            SettingsEntity settings = settingsService.getEntity();
            productDraftService.generateDraft(video, contextFrames, settings);
            video.setStatus(VideoStatus.DRAFT);
            video.setErrorMessage(null);
            return videoService.toResponse(videoRepository.save(video));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to prepare temp workspace for regeneration", ex);
        } finally {
            deleteRecursively(tempDir);
        }
    }

    @Transactional
    public VideoResponse regenerateCaptions(UUID id) {
        VideoEntity video = findVideo(id);
        if (video.getStatus() != VideoStatus.DRAFT && video.getStatus() != VideoStatus.FAILED) {
            throw new ValidationException("Only DRAFT or FAILED videos can regenerate captions");
        }
        SettingsEntity settings = settingsService.getEntity();
        productDraftService.generateCaptions(video, settings);
        return videoService.toResponse(videoRepository.save(video));
    }

    private void selectCandidateImage(VideoEntity video, double targetSecond) {
        List<CandidateImage> candidates = video.getCandidateImages();
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        CandidateImage chosen = candidates.stream()
                .min(Comparator.comparingDouble(c -> Math.abs(c.second() - targetSecond)))
                .orElse(candidates.getFirst());
        video.setImageKey(chosen.storageKey());
        video.setImageUrl(chosen.imageUrl());
        video.setImageSecond(BigDecimal.valueOf(chosen.second()));
    }

    private void promoteChosenImageToProducts(VideoEntity video) {
        String sourceRef = StringUtils.hasText(video.getImageUrl()) ? video.getImageUrl() : video.getImageKey();
        if (StringUtils.hasText(sourceRef)) {
            Path tempDir = null;
            try {
                tempDir = Files.createTempDirectory("manypost-approve-" + video.getId() + "-");
                Path imageFile = tempDir.resolve("product.jpg");
                storageService.download(sourceRef, imageFile, StorageResourceType.IMAGE);
                StorageUploadResult permanent = storageService.upload(
                        "products",
                        video.getId().toString(),
                        imageFile,
                        StorageResourceType.IMAGE
                );
                video.setImageKey(permanent.storageKey());
                video.setImageUrl(permanent.publicUrl());
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to copy product image to products/", ex);
            } finally {
                deleteRecursively(tempDir);
            }
        }
        cleanupTemporaryFrames(video);
    }

    private void cleanupTemporaryFrames(VideoEntity video) {
        List<CandidateImage> candidates = video.getCandidateImages();
        if (candidates == null) {
            return;
        }
        for (CandidateImage candidate : candidates) {
            if (StringUtils.hasText(candidate.storageKey()) && candidate.storageKey().startsWith("tmp/")) {
                storageService.delete(candidate.storageKey(), StorageResourceType.IMAGE, true);
            }
        }
        video.setCandidateImages(List.of());
    }

    private VideoEntity findVideo(UUID id) {
        return videoRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Video not found: " + id));
    }

    private String trimOrNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }
}
