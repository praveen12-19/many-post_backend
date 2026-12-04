package com.manypost.scheduler.worker;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.posting.service.PublishingService;
import com.manypost.product.service.DraftService;
import com.manypost.scheduler.repository.PostRunRepository;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import com.manypost.video.service.VideoProcessingService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class PostingSchedulerWorker {

    private static final Logger log = LoggerFactory.getLogger(PostingSchedulerWorker.class);
    private static final long CATCHUP_WINDOW_MINUTES = 120L;
    private static final long PRE_SLOT_PREP_MINUTES = 30L;

    private final SettingsService settingsService;
    private final PostRunRepository postRunRepository;
    private final PublishingService publishingService;
    private final VideoRepository videoRepository;
    private final DraftService draftService;
    private final VideoProcessingService videoProcessingService;
    private final AppProperties props;
    private final Clock clock;
    private final Notifier notifier;
    private final Set<String> preSlotNotified = ConcurrentHashMap.newKeySet();
    private final Set<String> manualSlotNotified = ConcurrentHashMap.newKeySet();

    public PostingSchedulerWorker(
            SettingsService settingsService,
            PostRunRepository postRunRepository,
            PublishingService publishingService,
            AppProperties props,
            Clock clock
    ) {
        this(settingsService, postRunRepository, publishingService, null, null, null, props, clock, null);
    }

    public PostingSchedulerWorker(
            SettingsService settingsService,
            PostRunRepository postRunRepository,
            PublishingService publishingService,
            AppProperties props,
            Clock clock,
            Notifier notifier
    ) {
        this(settingsService, postRunRepository, publishingService, null, null, null, props, clock, notifier);
    }

    public PostingSchedulerWorker(
            SettingsService settingsService,
            PostRunRepository postRunRepository,
            PublishingService publishingService,
            VideoRepository videoRepository,
            AppProperties props,
            Clock clock,
            Notifier notifier
    ) {
        this(settingsService, postRunRepository, publishingService, videoRepository, null, null, props, clock, notifier);
    }

    @Autowired
    public PostingSchedulerWorker(
            SettingsService settingsService,
            PostRunRepository postRunRepository,
            PublishingService publishingService,
            VideoRepository videoRepository,
            DraftService draftService,
            VideoProcessingService videoProcessingService,
            AppProperties props,
            Clock clock,
            Notifier notifier
    ) {
        this.settingsService = settingsService;
        this.postRunRepository = postRunRepository;
        this.publishingService = publishingService;
        this.videoRepository = videoRepository;
        this.draftService = draftService;
        this.videoProcessingService = videoProcessingService;
        this.props = props;
        this.clock = clock;
        this.notifier = notifier;
    }

    @Scheduled(fixedDelay = 60_000)
    public void tick() {
        if (props.scheduler() != null && !props.scheduler().enabled()) {
            return;
        }
        SettingsEntity settings = settingsService.getEntity();
        if (settings.isPaused()) {
            return;
        }

        LocalDate todayIst = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        List<String> slots = settingsService.computeTodaySlots(settings, todayIst, nowIst);

        checkPreSlotPreparation(todayIst, nowIst, settings, slots);

        for (String slot : slots) {
            LocalTime slotTime = LocalTime.parse(slot.trim());
            long minutesPast = ChronoUnit.MINUTES.between(slotTime, nowIst);
            if (!nowIst.isBefore(slotTime)
                    && minutesPast >= 0
                    && minutesPast <= CATCHUP_WINDOW_MINUTES
                    && !postRunRepository.existsByRunDateAndSlot(todayIst, slot)) {
                if (!settings.isAutoPublish()) {
                    notifyManualSlotDue(todayIst, slot);
                    return;
                }
                try {
                    publishingService.publishSlot(todayIst, slot);
                } catch (Exception ex) {
                    log.warn("Scheduled publish failed for {} {}: {}", todayIst, slot, ex.getMessage());
                    if (notifier != null) {
                        notifier.sendAlert("Video NOT published for " + slot + " IST slot: " + ex.getMessage());
                    }
                }
                return;
            }
        }
    }

    private void notifyManualSlotDue(LocalDate todayIst, String slot) {
        if (notifier == null) {
            return;
        }
        String key = todayIst + ":" + slot.trim();
        if (!manualSlotNotified.add(key)) {
            return;
        }
        long approvedCount = videoRepository != null ? videoRepository.countByStatus(VideoStatus.APPROVED) : 0L;
        if (approvedCount > 0) {
            String title = videoRepository.findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED)
                    .map(this::displayTitle)
                    .orElse("Queued video");
            notifier.sendReminderWithControls(
                    "Allocated slot " + slot + " IST arrived, but Auto Post is OFF. \"" + title
                            + "\" is waiting in Queue (" + approvedCount + " queued). Tap Post Now or turn Auto Post ON:",
                    false
            );
        } else {
            long draftCount = videoRepository != null ? videoRepository.countByStatus(VideoStatus.DRAFT) : 0L;
            String extra = draftCount > 0 ? " (" + draftCount + " draft(s) waiting for approval)" : "";
            notifier.sendReminderWithControls(
                    "Allocated slot " + slot + " IST arrived, Auto Post is OFF, and Queue is empty" + extra + ".",
                    false
            );
        }
    }

    private void checkPreSlotPreparation(
            LocalDate todayIst,
            LocalTime nowIst,
            SettingsEntity settings,
            List<String> slots
    ) {
        if (videoRepository == null) {
            return;
        }
        boolean autoPost = settings.isAutoPublish();
        for (String slot : slots) {
            LocalTime slotTime = LocalTime.parse(slot.trim());
            long secondsUntil = Duration.between(nowIst, slotTime).getSeconds();
            if (secondsUntil <= 0 || secondsUntil > PRE_SLOT_PREP_MINUTES * 60L) {
                continue;
            }
            if (postRunRepository.existsByRunDateAndSlot(todayIst, slot)) {
                continue;
            }

            long approvedCount = videoRepository.countByStatus(VideoStatus.APPROVED);
            String preparedTitle = null;
            if (approvedCount == 0) {
                preparedTitle = prepareNextVideoForSlot(autoPost);
                approvedCount = videoRepository.countByStatus(VideoStatus.APPROVED);
            }

            String key = todayIst + ":" + slot.trim();
            if (notifier == null || preSlotNotified.contains(key)) {
                continue;
            }

            long minutesUntil = Math.max(1L, (secondsUntil + 59L) / 60L);
            long draftCount = videoRepository.countByStatus(VideoStatus.DRAFT);
            long pendingPrepCount = videoRepository.countByStatus(VideoStatus.UPLOADED)
                    + videoRepository.countByStatus(VideoStatus.PROCESSING);

            if (approvedCount > 0) {
                Optional<VideoEntity> nextApproved = videoRepository
                        .findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
                String title = nextApproved.map(this::displayTitle)
                        .orElse(preparedTitle != null ? preparedTitle : "Queued video");
                String draftNote = draftCount > 0 ? ", " + draftCount + " draft(s) pending review" : "";
                String prepNote = preparedTitle != null ? "prepared and queued — " : "";
                String actionMode = autoPost
                        ? prepNote + "will auto-post at " + slot + " IST (in " + minutesUntil + " min). Auto Post is ON"
                        : "is ready for " + slot + " IST (in " + minutesUntil + " min), but Auto Post is OFF";
                notifier.sendReminderWithControls(
                        "Upcoming post: \"" + title + "\" " + actionMode
                                + " (" + approvedCount + " queued" + draftNote + ").",
                        autoPost
                );
                preSlotNotified.add(key);
            } else if (draftCount > 0) {
                notifier.sendReminderWithControls(
                        "Action needed! Post slot at " + slot + " IST (in " + minutesUntil
                                + " min), Auto Post is " + (autoPost ? "ON" : "OFF")
                                + ", but Queue is empty. Review & approve a draft now (" + draftCount + " pending):",
                        autoPost
                );
                videoRepository.findFirstByStatusOrderByCreatedAtAsc(VideoStatus.DRAFT)
                        .ifPresent(notifier::sendDraftForApproval);
                preSlotNotified.add(key);
            } else if (pendingPrepCount == 0) {
                notifier.sendReminderWithControls(
                        "Action needed! Post slot at " + slot + " IST (in " + minutesUntil
                                + " min), Auto Post is " + (autoPost ? "ON" : "OFF")
                                + ", but Queue and Drafts are empty. Upload and approve a video before " + slot + " IST.",
                        autoPost
                );
                preSlotNotified.add(key);
            }
        }
    }

    private String prepareNextVideoForSlot(boolean autoPost) {
        Optional<VideoEntity> readyDraft = findOldestReadyDraft();
        if (readyDraft.isEmpty() && isMediaProcessingEnabled()) {
            videoRepository.findFirstByStatusOrderByCreatedAtAsc(VideoStatus.UPLOADED).ifPresent(uploaded -> {
                try {
                    videoProcessingService.processVideo(uploaded.getId());
                } catch (Exception ex) {
                    log.warn("Pre-slot video processing failed for {}: {}", uploaded.getId(), ex.getMessage());
                }
            });
            readyDraft = findOldestReadyDraft();
        }
        if (!autoPost || draftService == null || readyDraft.isEmpty()) {
            return null;
        }
        VideoEntity draft = readyDraft.get();
        try {
            draftService.approveDraft(draft.getId(), null);
            return displayTitle(draft);
        } catch (Exception ex) {
            log.warn("Pre-slot auto-approve failed for {}: {}", draft.getId(), ex.getMessage());
            if (notifier != null) {
                notifier.sendAlert("Failed preparing \"" + displayTitle(draft) + "\" for queue: " + ex.getMessage());
            }
            return null;
        }
    }

    private Optional<VideoEntity> findOldestReadyDraft() {
        return videoRepository.findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.DRAFT).stream()
                .filter(v -> !v.isNeedsReview())
                .min(Comparator.comparing(VideoEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
    }

    private boolean isMediaProcessingEnabled() {
        return videoProcessingService != null
                && (props.media() == null || props.media().processingEnabled());
    }

    private String displayTitle(VideoEntity video) {
        if (StringUtils.hasText(video.getProductName())) {
            return video.getProductName().trim();
        }
        return StringUtils.hasText(video.getStorageKey()) ? video.getStorageKey() : video.getId().toString();
    }
}
