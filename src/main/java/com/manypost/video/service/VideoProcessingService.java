package com.manypost.video.service;

import com.manypost.common.domain.VideoStatus;
import com.manypost.media.FfmpegService;
import com.manypost.media.VideoProbeResult;
import com.manypost.product.service.DraftService;
import com.manypost.product.service.ProductDraftService;
import com.manypost.scheduler.repository.PostRunRepository;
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
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class VideoProcessingService {

    private static final Logger log = LoggerFactory.getLogger(VideoProcessingService.class);
    private static final long MIN_LEAD_MINUTES_FOR_AUTO_APPROVE = 30L;

    private final VideoRepository videoRepository;
    private final StorageService storageService;
    private final FfmpegService ffmpegService;
    private final SettingsService settingsService;
    private final ProductDraftService productDraftService;
    private final DraftService draftService;
    private final Notifier notifier;
    private final PostRunRepository postRunRepository;
    private final Clock clock;

    public VideoProcessingService(
            VideoRepository videoRepository,
            StorageService storageService,
            FfmpegService ffmpegService,
            SettingsService settingsService,
            ProductDraftService productDraftService,
            DraftService draftService,
            Notifier notifier
    ) {
        this(videoRepository, storageService, ffmpegService, settingsService,
                productDraftService, draftService, notifier, null, null);
    }

    @Autowired
    public VideoProcessingService(
            VideoRepository videoRepository,
            StorageService storageService,
            FfmpegService ffmpegService,
            SettingsService settingsService,
            ProductDraftService productDraftService,
            DraftService draftService,
            Notifier notifier,
            PostRunRepository postRunRepository,
            Clock clock
    ) {
        this.videoRepository = videoRepository;
        this.storageService = storageService;
        this.ffmpegService = ffmpegService;
        this.settingsService = settingsService;
        this.productDraftService = productDraftService;
        this.draftService = draftService;
        this.notifier = notifier;
        this.postRunRepository = postRunRepository;
        this.clock = clock;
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

            String shortNoticeSlot = findAssignedSlotWithinLeadWindow(settings, MIN_LEAD_MINUTES_FOR_AUTO_APPROVE);
            if (settings.isAutoPublish() && !video.isNeedsReview() && shortNoticeSlot == null) {
                draftService.approveDraft(video.getId(), null);
                String title = StringUtils.hasText(saved.getProductName())
                        ? saved.getProductName()
                        : saved.getStorageKey();
                notifier.sendAlert("Auto-published draft \"" + title + "\" to Approved queue.");
            } else {
                if (settings.isAutoPublish() && shortNoticeSlot != null) {
                    String title = StringUtils.hasText(saved.getProductName())
                            ? saved.getProductName()
                            : saved.getStorageKey();
                    notifier.sendAlert("Kept \"" + title + "\" in Drafts for review because its allocated slot ("
                            + shortNoticeSlot + " IST) is less than 30 minutes away.");
                }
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

    private String findAssignedSlotWithinLeadWindow(SettingsEntity settings, long minLeadMinutes) {
        if (clock == null) {
            return null;
        }
        LocalDate todayIst = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        List<String> todaySlots = settingsService.computeTodaySlots(settings, todayIst, nowIst);
        long approvedAhead = videoRepository.countByStatus(VideoStatus.APPROVED);

        List<String> upcomingUnrunSlots = todaySlots.stream()
                .filter(s -> {
                    LocalTime t = LocalTime.parse(s.trim());
                    return !t.isBefore(nowIst)
                            && (postRunRepository == null || !postRunRepository.existsByRunDateAndSlot(todayIst, s));
                })
                .sorted(Comparator.comparing(s -> LocalTime.parse(s.trim())))
                .toList();

        if (approvedAhead >= upcomingUnrunSlots.size()) {
            return null;
        }
        String assignedSlot = upcomingUnrunSlots.get((int) approvedAhead);
        LocalTime assignedTime = LocalTime.parse(assignedSlot.trim());
        long minutesUntil = ChronoUnit.MINUTES.between(nowIst, assignedTime);
        return minutesUntil < minLeadMinutes ? assignedSlot : null;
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
