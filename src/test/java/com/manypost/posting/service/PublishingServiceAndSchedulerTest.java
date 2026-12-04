package com.manypost.posting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.caption.GeneratedCaption;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.CaptionLanguage;
import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.common.domain.VideoStatus;
import com.manypost.media.FfmpegService;
import com.manypost.media.MediaCommandRunner;
import com.manypost.posting.dto.PostResponse;
import com.manypost.posting.dto.RunNowResponse;
import com.manypost.posting.publisher.PlatformPublisher;
import com.manypost.posting.publisher.PublishResult;
import com.manypost.product.service.DraftService;
import com.manypost.product.service.ProductDraftService;
import com.manypost.scheduler.entity.PostRunEntity;
import com.manypost.scheduler.repository.PostRunRepository;
import com.manypost.scheduler.worker.PostingSchedulerWorker;
import com.manypost.settings.dto.UpdateSettingsRequest;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import com.manypost.settings.service.SettingsService;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.repository.PostRepository;
import com.manypost.storage.DirectUploadParams;
import com.manypost.storage.StorageObjectSummary;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.storage.StorageUploadResult;
import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import com.manypost.video.service.VideoProcessingService;
import com.manypost.video.service.VideoProcessingWorker;
import com.manypost.video.service.VideoService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;

class PublishingServiceAndSchedulerTest {

    private InMemoryVideoRepo videoRepo;
    private InMemoryPostRepo postRepo;
    private InMemoryPostRunRepo postRunRepo;
    private SettingsEntity settings;
    private SettingsService settingsService;
    private List<String> telegramAlerts;
    private boolean igShouldFail;
    private PublishingService publishingService;
    private PostingSchedulerWorker worker;
    private Clock clock;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-12-01T13:35:00Z"), ZoneId.of("Asia/Kolkata")); // 19:05 IST
        videoRepo = new InMemoryVideoRepo();
        postRepo = new InMemoryPostRepo();
        postRunRepo = new InMemoryPostRunRepo();
        settings = new SettingsEntity();
        settings.setId(1);
        settings.setPostsPerDay(1);
        settings.setPostTimes(List.of("19:00"));
        settings.setPlatformsEnabled(List.of("YOUTUBE", "INSTAGRAM"));
        settings.setLowQueueThreshold(2);
        settingsService = new SettingsService(new InMemorySettingsRepo(settings), clock);

        telegramAlerts = new ArrayList<>();
        Notifier notifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "12345"; }
            @Override public void sendMessage(String chatId, String text) { telegramAlerts.add(text); }
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {}
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        });

        igShouldFail = true;
        PlatformPublisher ytPub = new PlatformPublisher() {
            @Override public Platform platform() { return Platform.YOUTUBE; }
            @Override public PublishResult publish(VideoEntity v, GeneratedCaption c) {
                return new PublishResult("yt-1", "https://youtube.com/shorts/yt-1");
            }
        };
        PlatformPublisher igPub = new PlatformPublisher() {
            @Override public Platform platform() { return Platform.INSTAGRAM; }
            @Override public PublishResult publish(VideoEntity v, GeneratedCaption c) {
                if (igShouldFail) {
                    throw new IllegalStateException("IG temporary error");
                }
                return new PublishResult("ig-1", "https://www.instagram.com/reel/ig-1/");
            }
        };

        publishingService = new PublishingService(
                videoRepo,
                postRepo,
                postRunRepo,
                settingsService,
                (v, p, s) -> new GeneratedCaption("Kurti", "Caption for " + p.name(), List.of("kurti")),
                notifier,
                v -> {},
                List.of(ytPub, igPub),
                clock
        );

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null, null,
                null, null, new AppProperties.Scheduler(true)
        );
        worker = new PostingSchedulerWorker(settingsService, postRunRepo, publishingService, props, clock);
    }

    @Test
    void publishSlot_partialFailureRetryAndLowQueueAlert_andIdempotency() {
        UUID vid1 = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(vid1);
        video.setStorageKey("videos/" + vid1);
        video.setProductName("Cotton Kurti");
        video.setStatus(VideoStatus.APPROVED);
        video.setQueuePosition(1);
        video.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        videoRepo.save(video);

        // Paused scheduler does nothing
        settings.setPaused(true);
        settings.setAutoPublish(true);
        worker.tick();
        assertEquals(VideoStatus.APPROVED, videoRepo.findById(vid1).orElseThrow().getStatus());

        // When Auto Post is OFF, allocated time does not auto-publish
        settings.setPaused(false);
        settings.setAutoPublish(false);
        worker.tick();
        assertEquals(VideoStatus.APPROVED, videoRepo.findById(vid1).orElseThrow().getStatus());

        // When Auto Post is ON, tick at 19:05 IST picks up 19:00 slot automatically
        settings.setAutoPublish(true);
        worker.tick();

        VideoEntity afterTick = videoRepo.findById(vid1).orElseThrow();
        assertEquals(VideoStatus.PARTIAL, afterTick.getStatus());
        assertNull(afterTick.getQueuePosition());
        assertEquals(1, postRunRepo.runs.size());
        assertEquals("PARTIAL", postRunRepo.runs.getFirst().getStatus());

        PostEntity failedIg = postRepo.findByVideoIdAndPlatform(vid1, Platform.INSTAGRAM).orElseThrow();
        assertEquals(PostStatus.FAILED, failedIg.getStatus());
        assertEquals(3, failedIg.getAttempts());
        assertTrue(telegramAlerts.stream().anyMatch(m -> m.contains("Low queue alert")));

        // Re-running the same slot is idempotent
        RunNowResponse duplicate = publishingService.publishSlot(LocalDate.of(2026, 12, 1), "19:00");
        assertNull(duplicate);

        // Retry IG post once fixed -> upgrades video from PARTIAL to POSTED
        igShouldFail = false;
        PostResponse retried = publishingService.retryPost(failedIg.getId());
        assertEquals(PostStatus.PUBLISHED, retried.status());
        assertEquals(VideoStatus.POSTED, videoRepo.findById(vid1).orElseThrow().getStatus());
    }

    @Test
    void publishNow_prefersSavedDraftCaptionsWhenPresent() {
        igShouldFail = false;
        UUID vid = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(vid);
        video.setStorageKey("videos/" + vid);
        video.setProductName("Saved Caption Kurti");
        video.setIgCaption("Custom approved IG caption");
        video.setYtTitle("Custom YT Title #Shorts");
        video.setYtDescription("Custom approved YT description");
        video.setStatus(VideoStatus.APPROVED);
        video.setQueuePosition(1);
        video.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        videoRepo.save(video);

        RunNowResponse response = publishingService.publishNow();
        assertEquals(vid, response.videoId());

        PostEntity igPost = postRepo.findByVideoIdAndPlatform(vid, Platform.INSTAGRAM).orElseThrow();
        assertEquals("Custom approved IG caption", igPost.getCaption());

        PostEntity ytPost = postRepo.findByVideoIdAndPlatform(vid, Platform.YOUTUBE).orElseThrow();
        assertEquals("Custom YT Title #Shorts", ytPost.getTitle());
        assertEquals("Custom approved YT description", ytPost.getCaption());
    }

    @Test
    void preSlotPreparation_remindsAndSendsDraft30MinutesBeforeSlot_oncePerSlot() {
        // 18:30 IST is exactly 30 minutes before 19:00 IST slot
        Clock preSlotClock = Clock.fixed(Instant.parse("2026-12-01T13:00:00Z"), ZoneId.of("Asia/Kolkata"));
        settings.setAutoPublish(true);
        List<String> sentKeyboards = new ArrayList<>();
        List<List<List<InlineButton>>> capturedButtons = new ArrayList<>();
        Notifier trackingNotifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "12345"; }
            @Override public void sendMessage(String chatId, String text) {}
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {
                sentKeyboards.add(text);
                capturedButtons.add(rows);
            }
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        });

        UUID draftId = UUID.randomUUID();
        VideoEntity draft = new VideoEntity();
        draft.setId(draftId);
        draft.setStorageKey("videos/" + draftId);
        draft.setProductName("Emerald Maxi Dress");
        draft.setAffiliateLink("https://meesho.com/dress");
        draft.setStatus(VideoStatus.DRAFT);
        draft.setCreatedAt(Instant.parse("2026-12-01T12:00:00Z"));
        videoRepo.save(draft);

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null, null,
                null, null, new AppProperties.Scheduler(true)
        );
        PostingSchedulerWorker preSlotWorker = new PostingSchedulerWorker(
                settingsService, postRunRepo, publishingService, videoRepo, props, preSlotClock, trackingNotifier);

        preSlotWorker.tick();
        preSlotWorker.tick(); // second tick must not duplicate pre-slot reminder

        assertEquals(2, sentKeyboards.size());
        assertTrue(sentKeyboards.get(0).contains("Action needed"));
        assertTrue(sentKeyboards.get(0).contains("19:00 IST"));
        assertTrue(sentKeyboards.get(0).contains("Auto Post is ON"));
        assertEquals("sched:postnow", capturedButtons.get(0).get(0).get(0).callbackData());
        assertEquals("sched:autopost:off", capturedButtons.get(0).get(0).get(1).callbackData());
        assertTrue(sentKeyboards.get(1).contains("Emerald Maxi Dress"));
    }

    @Test
    void testCase1_twoSlotsUpdated_preparesSecondVideoInQueue30MinutesBeforeSlotAndPostsAtSlot() {
        igShouldFail = false;
        ZoneId ist = ZoneId.of("Asia/Kolkata");
        AtomicReference<Instant> currentInstant = new AtomicReference<>(Instant.parse("2026-12-01T12:00:00Z")); // 17:30 IST
        Clock mutableClock = new Clock() {
            @Override public ZoneId getZone() { return ist; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return currentInstant.get(); }
        };

        SettingsService localSettingsService = new SettingsService(new InMemorySettingsRepo(settings), mutableClock);
        localSettingsService.setTodayOverride(1); // simulate stale override before settings update
        localSettingsService.updateSettings(new UpdateSettingsRequest(
                2,
                List.of("12:00", "18:00"),
                false,
                "@nexoracollection",
                CaptionLanguage.EN,
                List.of("Kurtis"),
                List.of("Women"),
                BigDecimal.valueOf(2.0),
                true,
                List.of(Platform.YOUTUBE, Platform.INSTAGRAM),
                "22:00",
                2
        ));

        // Slot 1 (12:00 IST) has already run
        PostRunEntity slot1Run = new PostRunEntity();
        slot1Run.setId(UUID.randomUUID());
        slot1Run.setRunDate(LocalDate.of(2026, 12, 1));
        slot1Run.setSlot("12:00");
        slot1Run.setStatus("POSTED");
        slot1Run.setCreatedAt(Instant.parse("2026-12-01T06:30:00Z"));
        postRunRepo.save(slot1Run);

        // Video 2 is sitting in DRAFT (ready, does not need review)
        UUID vid2 = UUID.randomUUID();
        VideoEntity video2 = new VideoEntity();
        video2.setId(vid2);
        video2.setStorageKey("videos/" + vid2);
        video2.setProductName("Festive Silk Kurti");
        video2.setCategory("Kurtis");
        video2.setGender("Women");
        video2.setDescription("Festive silk kurti ready for slot 2");
        video2.setAffiliateLink("https://meesho.com/2");
        video2.setNeedsReview(false);
        video2.setStatus(VideoStatus.DRAFT);
        video2.setCreatedAt(Instant.parse("2026-11-30T10:00:00Z"));
        videoRepo.save(video2);

        List<String> sentReminders = new ArrayList<>();
        Notifier trackingNotifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "12345"; }
            @Override public void sendMessage(String chatId, String text) { sentReminders.add(text); }
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) { sentReminders.add(text); }
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        });

        StorageService noopStorage = new StorageService() {
            @Override public String provider() { return "cloudinary"; }
            @Override public DirectUploadParams createDirectUploadParams(String f, String p, String c) { return null; }
            @Override public StorageUploadResult upload(String f, String p, Path file, StorageResourceType r) {
                return new StorageUploadResult(f + "/" + p, "https://example.com/" + f + "/" + p);
            }
            @Override public String getPublicUrl(String k, StorageResourceType r) { return null; }
            @Override public void download(String k, Path t, StorageResourceType r) {}
            @Override public void delete(String k, StorageResourceType r, boolean inv) {}
            @Override public List<StorageObjectSummary> listOlderThan(String p, Instant c, StorageResourceType r) { return List.of(); }
        };
        FfmpegService dummyFfmpeg = new FfmpegService((cmd, timeout) -> new MediaCommandRunner.CommandResult(0, "{}", ""), new ObjectMapper(),
                new AppProperties("Asia/Kolkata", null, null, null, null, new AppProperties.Media("ffmpeg", "ffprobe", 60, true), null, null));
        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        ProductDraftService productDraftService = new ProductDraftService((p, imgs) -> "{}", loader, new ObjectMapper());
        VideoService videoService = new VideoService(videoRepo, noopStorage, mutableClock);
        DraftService draftService = new DraftService(videoRepo, videoService, localSettingsService, noopStorage, dummyFfmpeg, productDraftService, mutableClock);
        PublishingService localPubService = new PublishingService(
                videoRepo,
                postRepo,
                postRunRepo,
                localSettingsService,
                (v, p, s) -> new GeneratedCaption("Kurti", "Caption for " + p.name(), List.of("kurti")),
                trackingNotifier,
                v -> {},
                List.of(
                        new PlatformPublisher() {
                            @Override public Platform platform() { return Platform.YOUTUBE; }
                            @Override public PublishResult publish(VideoEntity v, GeneratedCaption c) {
                                return new PublishResult("yt-2", "https://youtube.com/shorts/yt-2");
                            }
                        },
                        new PlatformPublisher() {
                            @Override public Platform platform() { return Platform.INSTAGRAM; }
                            @Override public PublishResult publish(VideoEntity v, GeneratedCaption c) {
                                return new PublishResult("ig-2", "https://www.instagram.com/reel/ig-2/");
                            }
                        }
                ),
                mutableClock
        );
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null,
                new AppProperties.Media("ffmpeg", "ffprobe", 60, true),
                null, null, null, null, new AppProperties.Scheduler(true)
        );
        PostingSchedulerWorker slotWorker = new PostingSchedulerWorker(
                localSettingsService, postRunRepo, localPubService, videoRepo, draftService, null, props, mutableClock, trackingNotifier
        );

        // At 17:30 IST (30 mins before 18:00 IST slot 2): must prepare video into APPROVED queue and wait
        slotWorker.tick();

        VideoEntity queued = videoRepo.findById(vid2).orElseThrow();
        assertEquals(VideoStatus.APPROVED, queued.getStatus());
        assertEquals(1, queued.getQueuePosition());
        assertFalse(postRunRepo.existsByRunDateAndSlot(LocalDate.of(2026, 12, 1), "18:00"));
        assertTrue(sentReminders.stream().anyMatch(m -> m.contains("prepared and queued") && m.contains("18:00 IST")));

        // At 18:00 IST: slot 2 publishes the prepared video from the queue
        currentInstant.set(Instant.parse("2026-12-01T12:30:00Z"));
        slotWorker.tick();

        VideoEntity posted = videoRepo.findById(vid2).orElseThrow();
        assertEquals(VideoStatus.POSTED, posted.getStatus());
        assertNull(posted.getQueuePosition());
        assertTrue(postRunRepo.existsByRunDateAndSlot(LocalDate.of(2026, 12, 1), "18:00"));
    }

    @Test
    void testCase1_uploadedVideoWithin30MinWindow_isProcessedAndQueuedBeforeSlot_andStuckProcessingRecovers() {
        igShouldFail = false;
        ZoneId ist = ZoneId.of("Asia/Kolkata");
        Clock prepClock = Clock.fixed(Instant.parse("2026-12-01T12:10:00Z"), ist); // 17:40 IST (20 mins before 18:00 IST)

        SettingsService localSettingsService = new SettingsService(new InMemorySettingsRepo(settings), prepClock);
        localSettingsService.setTodayOverride(1);
        // Updating posts/day and postTimes via Telegram-style setters must also clear todayOverride
        localSettingsService.setPostsPerDay(2);
        localSettingsService.setPostTimes(List.of("12:00", "18:00"));
        settings.setAutoPublish(true);
        assertEquals(List.of("12:00", "18:00"),
                localSettingsService.computeTodaySlots(settings, LocalDate.of(2026, 12, 1), java.time.LocalTime.of(17, 40)));

        PostRunEntity slot1Run = new PostRunEntity();
        slot1Run.setId(UUID.randomUUID());
        slot1Run.setRunDate(LocalDate.of(2026, 12, 1));
        slot1Run.setSlot("12:00");
        slot1Run.setStatus("POSTED");
        slot1Run.setCreatedAt(Instant.parse("2026-12-01T06:30:00Z"));
        postRunRepo.save(slot1Run);

        // Simulate a video that was stuck in PROCESSING during a restart
        UUID vid2 = UUID.randomUUID();
        VideoEntity video2 = new VideoEntity();
        video2.setId(vid2);
        video2.setStorageKey("videos/" + vid2);
        video2.setPublicUrl("https://res.cloudinary.com/demo/video/upload/videos/" + vid2 + ".mp4");
        video2.setAffiliateLink("https://meesho.com/2");
        video2.setStatus(VideoStatus.PROCESSING);
        video2.setCreatedAt(Instant.parse("2026-11-30T10:00:00Z"));
        videoRepo.save(video2);

        StorageService stubStorage = new StorageService() {
            @Override public String provider() { return "cloudinary"; }
            @Override public DirectUploadParams createDirectUploadParams(String f, String p, String c) { return null; }
            @Override public StorageUploadResult upload(String f, String p, Path file, StorageResourceType r) {
                return new StorageUploadResult(f + "/" + p, "https://res.cloudinary.com/demo/image/upload/" + f + "/" + p + ".jpg");
            }
            @Override public String getPublicUrl(String k, StorageResourceType r) { return null; }
            @Override public void download(String k, Path t, StorageResourceType r) {
                try { Files.writeString(t, "fake"); } catch (Exception ignored) {}
            }
            @Override public void delete(String k, StorageResourceType r, boolean inv) {}
            @Override public List<StorageObjectSummary> listOlderThan(String p, Instant c, StorageResourceType r) { return List.of(); }
        };
        String ffprobeJson = """
                {
                  "streams": [{ "codec_type": "video", "width": 1080, "height": 1920 }],
                  "format": { "duration": "12.0" }
                }
                """;
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null,
                new AppProperties.Media("ffmpeg", "ffprobe", 60, true),
                null, null, null, null, new AppProperties.Scheduler(true)
        );
        FfmpegService ffmpegService = new FfmpegService(
                (cmd, timeout) -> {
                    if (cmd.contains("ffprobe")) {
                        return new MediaCommandRunner.CommandResult(0, ffprobeJson, "");
                    }
                    try { Files.writeString(Path.of(cmd.getLast()), "fake-jpg"); } catch (Exception ignored) {}
                    return new MediaCommandRunner.CommandResult(0, "", "");
                },
                new ObjectMapper(),
                props
        );
        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        ProductDraftService productDraftService = new ProductDraftService(
                (prompt, images) -> """
                        {
                          "productName": "Printed Anarkali Set",
                          "category": "Kurtis",
                          "gender": "Women",
                          "description": "Printed anarkali kurti set."
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        settings.setCategories(List.of("Kurtis"));
        settings.setGenders(List.of("Women"));

        Notifier noopNotifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return false; }
            @Override public String ownerChatId() { return null; }
            @Override public void sendMessage(String chatId, String text) {}
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {}
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        });
        VideoService videoService = new VideoService(videoRepo, stubStorage, prepClock);
        DraftService draftService = new DraftService(videoRepo, videoService, localSettingsService, stubStorage, ffmpegService, productDraftService, prepClock);
        VideoProcessingService processingService = new VideoProcessingService(
                videoRepo, stubStorage, ffmpegService, localSettingsService, productDraftService, draftService, noopNotifier, postRunRepo, prepClock
        );
        VideoProcessingWorker processingWorker = new VideoProcessingWorker(videoRepo, processingService, props);

        // Startup recovery puts stuck PROCESSING video back to UPLOADED
        processingWorker.recoverStuckProcessingVideos();
        assertEquals(VideoStatus.UPLOADED, videoRepo.findById(vid2).orElseThrow().getStatus());

        // Pre-slot scheduler tick processes UPLOADED -> DRAFT -> APPROVED queue waiting for 18:00 IST
        PostingSchedulerWorker slotWorker = new PostingSchedulerWorker(
                localSettingsService, postRunRepo, publishingService, videoRepo, draftService, processingService, props, prepClock, null
        );
        slotWorker.tick();

        VideoEntity queued = videoRepo.findById(vid2).orElseThrow();
        assertEquals(VideoStatus.APPROVED, queued.getStatus());
        assertEquals(1, queued.getQueuePosition());
    }

    private static class InMemoryPostRunRepo implements PostRunRepository {
        final List<PostRunEntity> runs = new ArrayList<>();
        @Override public <S extends PostRunEntity> S save(S e) {
            runs.removeIf(r -> r.getId().equals(e.getId()));
            runs.add(e);
            return e;
        }
        @Override public Optional<PostRunEntity> findFirstByOrderByCreatedAtDesc() {
            return runs.stream().max(Comparator.comparing(PostRunEntity::getCreatedAt));
        }
        @Override public boolean existsByRunDateAndSlot(LocalDate d, String s) {
            return runs.stream().anyMatch(r -> r.getRunDate().equals(d) && r.getSlot().equals(s));
        }
        @Override public Optional<PostRunEntity> findByRunDateAndSlot(LocalDate d, String s) {
            return runs.stream().filter(r -> r.getRunDate().equals(d) && r.getSlot().equals(s)).findFirst();
        }
        @Override public List<PostRunEntity> findByVideoId(UUID videoId) {
            return runs.stream().filter(r -> videoId.equals(r.getVideoId())).toList();
        }
        @Override public void flush() {}
        @Override public <S extends PostRunEntity> S saveAndFlush(S e) { return save(e); }
        @Override public <S extends PostRunEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<PostRunEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public PostRunEntity getOne(UUID id) { return null; }
        @Override @Deprecated @SuppressWarnings("deprecation") public PostRunEntity getById(UUID id) { return null; }
        @Override public PostRunEntity getReferenceById(UUID id) { return null; }
        @Override public <S extends PostRunEntity> List<S> findAll(Example<S> ex) { return List.of(); }
        @Override public <S extends PostRunEntity> List<S> findAll(Example<S> ex, Sort s) { return List.of(); }
        @Override public <S extends PostRunEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public Optional<PostRunEntity> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public List<PostRunEntity> findAll() { return runs; }
        @Override public List<PostRunEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public long count() { return runs.size(); }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(PostRunEntity e) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends PostRunEntity> es) {}
        @Override public void deleteAll() { runs.clear(); }
        @Override public List<PostRunEntity> findAll(Sort s) { return runs; }
        @Override public Page<PostRunEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends PostRunEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends PostRunEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends PostRunEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends PostRunEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends PostRunEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }

    private static class InMemoryPostRepo implements PostRepository {
        final Map<UUID, PostEntity> store = new HashMap<>();
        @Override public <S extends PostEntity> S save(S e) { store.put(e.getId(), e); return e; }
        @Override public List<PostEntity> findByVideoId(UUID vid) {
            return store.values().stream().filter(p -> p.getVideoId().equals(vid)).toList();
        }
        @Override public Optional<PostEntity> findByVideoIdAndPlatform(UUID vid, Platform platform) {
            return store.values().stream().filter(p -> p.getVideoId().equals(vid) && p.getPlatform() == platform).findFirst();
        }
        @Override public Page<PostEntity> findAllByOrderByPublishedAtDesc(Pageable pageable) { return Page.empty(); }
        @Override public List<PostEntity> findByStatusAndPublishedAtAfter(PostStatus status, Instant publishedAfter) { return List.of(); }
        @Override public void deleteByVideoId(UUID videoId) {
            store.values().removeIf(p -> p.getVideoId().equals(videoId));
        }
        @Override public Optional<PostEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
        @Override public void flush() {}
        @Override public <S extends PostEntity> S saveAndFlush(S e) { return save(e); }
        @Override public <S extends PostEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<PostEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public PostEntity getOne(UUID id) { return store.get(id); }
        @Override @Deprecated @SuppressWarnings("deprecation") public PostEntity getById(UUID id) { return store.get(id); }
        @Override public PostEntity getReferenceById(UUID id) { return store.get(id); }
        @Override public <S extends PostEntity> List<S> findAll(Example<S> ex) { return List.of(); }
        @Override public <S extends PostEntity> List<S> findAll(Example<S> ex, Sort s) { return List.of(); }
        @Override public <S extends PostEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public List<PostEntity> findAll() { return List.copyOf(store.values()); }
        @Override public List<PostEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public boolean existsById(UUID id) { return store.containsKey(id); }
        @Override public long count() { return store.size(); }
        @Override public void deleteById(UUID id) { store.remove(id); }
        @Override public void delete(PostEntity e) { store.remove(e.getId()); }
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends PostEntity> es) {}
        @Override public void deleteAll() { store.clear(); }
        @Override public List<PostEntity> findAll(Sort s) { return findAll(); }
        @Override public Page<PostEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends PostEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends PostEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends PostEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends PostEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends PostEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }

    private static class InMemorySettingsRepo implements SettingsRepository {
        private SettingsEntity entity;
        InMemorySettingsRepo(SettingsEntity entity) { this.entity = entity; }
        @Override public Optional<SettingsEntity> findById(Integer id) { return Optional.ofNullable(entity); }
        @Override public <S extends SettingsEntity> S save(S s) { this.entity = s; return s; }
        @Override public void flush() {}
        @Override public <S extends SettingsEntity> S saveAndFlush(S s) { return save(s); }
        @Override public <S extends SettingsEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<SettingsEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<Integer> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public SettingsEntity getOne(Integer id) { return entity; }
        @Override @Deprecated @SuppressWarnings("deprecation") public SettingsEntity getById(Integer id) { return entity; }
        @Override public SettingsEntity getReferenceById(Integer id) { return entity; }
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> ex) { return List.of(); }
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> ex, Sort s) { return List.of(); }
        @Override public <S extends SettingsEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public List<SettingsEntity> findAll() { return List.of(entity); }
        @Override public List<SettingsEntity> findAllById(Iterable<Integer> ids) { return List.of(); }
        @Override public boolean existsById(Integer id) { return true; }
        @Override public long count() { return 1; }
        @Override public void deleteById(Integer id) {}
        @Override public void delete(SettingsEntity e) {}
        @Override public void deleteAllById(Iterable<? extends Integer> ids) {}
        @Override public void deleteAll(Iterable<? extends SettingsEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<SettingsEntity> findAll(Sort s) { return findAll(); }
        @Override public Page<SettingsEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends SettingsEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends SettingsEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends SettingsEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }

    private static class InMemoryVideoRepo implements VideoRepository {
        final Map<UUID, VideoEntity> store = new HashMap<>();
        @Override public List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(VideoStatus status, Instant cutoff) { return List.of(); }
        @Override public Page<VideoEntity> findByStatusOrderByCreatedAtDesc(VideoStatus status, Pageable pageable) { return Page.empty(); }
        @Override public Page<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status, Pageable pageable) { return Page.empty(); }
        @Override public List<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status) {
            return store.values().stream()
                    .filter(v -> v.getStatus() == status)
                    .sorted(Comparator.comparing(VideoEntity::getQueuePosition, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
        }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status) {
            return findByStatusOrderByQueuePositionAscCreatedAtAsc(status).stream().findFirst();
        }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus status) {
            return store.values().stream()
                    .filter(v -> v.getStatus() == status)
                    .min(Comparator.comparing(VideoEntity::getCreatedAt));
        }
        @Override public long countByStatus(VideoStatus status) {
            return store.values().stream().filter(v -> v.getStatus() == status).count();
        }
        @Override public Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable pageable) { return Page.empty(); }
        @Override public <S extends VideoEntity> S save(S e) { store.put(e.getId(), e); return e; }
        @Override public Optional<VideoEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
        @Override public void flush() {}
        @Override public <S extends VideoEntity> S saveAndFlush(S e) { return save(e); }
        @Override public <S extends VideoEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<VideoEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public VideoEntity getOne(UUID id) { return store.get(id); }
        @Override @Deprecated @SuppressWarnings("deprecation") public VideoEntity getById(UUID id) { return store.get(id); }
        @Override public VideoEntity getReferenceById(UUID id) { return store.get(id); }
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> ex) { return List.of(); }
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> ex, Sort s) { return List.of(); }
        @Override public <S extends VideoEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public List<VideoEntity> findAll() { return List.copyOf(store.values()); }
        @Override public List<VideoEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public boolean existsById(UUID id) { return store.containsKey(id); }
        @Override public long count() { return store.size(); }
        @Override public void deleteById(UUID id) { store.remove(id); }
        @Override public void delete(VideoEntity e) { store.remove(e.getId()); }
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends VideoEntity> es) {}
        @Override public void deleteAll() { store.clear(); }
        @Override public List<VideoEntity> findAll(Sort s) { return findAll(); }
        @Override public Page<VideoEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends VideoEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends VideoEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends VideoEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }
}
