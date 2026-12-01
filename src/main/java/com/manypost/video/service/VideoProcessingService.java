package com.manypost.video.service;

import com.manypost.common.domain.VideoStatus;
import com.manypost.media.FfmpegService;
import com.manypost.media.VideoProbeResult;
import com.manypost.product.service.DraftService;
import com.manypost.product.service.ProductDraftService;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.storage.StorageUploadResult;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class VideoProcessingService {

    private static final Logger log = LoggerFactory.getLogger(VideoProcessingService.class);

    private final VideoRepository videoRepository;
    private final StorageService storageService;
    private final FfmpegService ffmpegService;
    private final SettingsService settingsService;
    private final ProductDraftService productDraftService;
    private final DraftService draftService;
    private final Notifier notifier;

    public VideoProcessingService(
            VideoRepository videoRepository,
            StorageService storageService,
            FfmpegService ffmpegService,
            SettingsService settingsService,
            ProductDraftService productDraftService,
            DraftService draftService,
            Notifier notifier
    ) {
        this.videoRepository = videoRepository;
        this.storageService = storageService;
        this.ffmpegService = ffmpegService;
        this.settingsService = settingsService;
        this.productDraftService = productDraftService;
        this.draftService = draftService;
        this.notifier = notifier;
    }

    public void processVideo(UUID videoId) {
        VideoEntity video = videoRepository.findById(videoId).orElse(null);
        if (video == null || video.getStatus() != VideoStatus.UPLOADED) {
            return;
        }

        video.setStatus(VideoStatus.PROCESSING);
        video.setErrorMessage(null);
        videoRepository.save(video);

        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("manypost-video-" + videoId + "-");
            Path videoFile = tempDir.resolve("source.mp4");
            String sourceRef = StringUtils.hasText(video.getPublicUrl())
                    ? video.getPublicUrl()
                    : video.getStorageKey();
            storageService.download(sourceRef, videoFile, StorageResourceType.VIDEO);

            VideoProbeResult probe = ffmpegService.probe(videoFile);
            video.setDurationSec(probe.durationSec());

            List<FfmpegService.CandidateFrame> extracted = ffmpegService.extractCandidateFrames(
                    videoFile,
                    probe.durationSec().doubleValue(),
                    tempDir
            );

            List<CandidateImage> uploadedCandidates = new ArrayList<>();
            for (int i = 0; i < extracted.size(); i++) {
                FfmpegService.CandidateFrame frame = extracted.get(i);
                StorageUploadResult uploaded = storageService.upload(
                        "tmp",
                        videoId + "_frame_" + (i + 1),
                        frame.filePath(),
                        StorageResourceType.IMAGE
                );
                uploadedCandidates.add(new CandidateImage(frame.second(), uploaded.storageKey(), uploaded.publicUrl()));
            }

            SettingsEntity settings = settingsService.getEntity();
            double preferredSec = settings.getImageSecond() != null
                    ? settings.getImageSecond().doubleValue()
                    : 2.0;

            CandidateImage chosen = uploadedCandidates.stream()
                    .min(Comparator.comparingDouble(c -> Math.abs(c.second() - preferredSec)))
                    .orElse(uploadedCandidates.getFirst());

            video.setCandidateImages(uploadedCandidates);
            video.setImageKey(chosen.storageKey());
            video.setImageUrl(chosen.imageUrl());
            video.setImageSecond(BigDecimal.valueOf(chosen.second()));

            List<Path> contextFrames = ffmpegService.extractContextFrames(
                    videoFile,
                    probe.durationSec().doubleValue(),
                    5,
                    tempDir
            );
            productDraftService.generateDraft(video, contextFrames, settings);

            video.setStatus(VideoStatus.DRAFT);
            video.setErrorMessage(null);
            VideoEntity saved = videoRepository.save(video);

            if (settings.isAutoPublish() && !video.isNeedsReview()) {
                draftService.approveDraft(video.getId(), null);
                String title = StringUtils.hasText(saved.getProductName())
                        ? saved.getProductName()
                        : saved.getStorageKey();
                notifier.sendAlert("Auto-published draft \"" + title + "\" to Approved queue.");
            } else {
                notifier.sendDraftForApproval(saved);
            }
        } catch (Exception ex) {
            log.warn("Failed to process video {}: {}", videoId, ex.getMessage());
            video.setStatus(VideoStatus.FAILED);
            video.setErrorMessage(truncate(ex.getMessage(), 500));
            videoRepository.save(video);
            notifier.sendAlert("Video processing failed for \""
                    + video.getStorageKey() + "\": " + truncate(ex.getMessage(), 200));
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private String truncate(String msg, int maxLen) {
        if (!StringUtils.hasText(msg)) {
            return "Video processing failed";
        }
        return msg.length() > maxLen ? msg.substring(0, maxLen) : msg;
    }

    private void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // Best-effort cleanup of temp directory.
                        }
                    });
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }
}
