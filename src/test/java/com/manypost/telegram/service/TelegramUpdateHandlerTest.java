package com.manypost.telegram.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.media.FfmpegService;
import com.manypost.media.MediaCommandRunner;
import com.manypost.product.service.DraftService;
import com.manypost.product.service.ProductDraftService;
import com.manypost.scheduler.entity.PostRunEntity;
import com.manypost.scheduler.repository.PostRunRepository;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import com.manypost.settings.service.SettingsService;
import com.manypost.storage.DirectUploadParams;
import com.manypost.storage.StorageObjectSummary;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.storage.StorageUploadResult;
import com.manypost.telegram.dto.TelegramDtos.TelegramCallbackQuery;
import com.manypost.telegram.dto.TelegramDtos.TelegramChat;
import com.manypost.telegram.dto.TelegramDtos.TelegramMessage;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.dto.TelegramDtos.TelegramUser;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import com.manypost.video.service.VideoService;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;

class TelegramUpdateHandlerTest {

    private static final long OWNER_CHAT_ID = 123456L;

    private NotifierTest.RecordingGateway gateway;
    private SettingsEntity settings;
    private InMemoryVideoRepo videoRepo;
    private InMemoryPostRunRepo postRunRepo;
    private TelegramUpdateHandler handler;
    private boolean postNowCalled;
    private boolean reportCalled;

    @BeforeEach
    void setUp() {
        gateway = new NotifierTest.RecordingGateway(true, String.valueOf(OWNER_CHAT_ID));
        settings = new SettingsEntity();
        settings.setId(1);
        settings.setPostsPerDay(1);
        settings.setPostTimes(List.of("19:00"));
        settings.setPlatformsEnabled(List.of("INSTAGRAM", "YOUTUBE", "FACEBOOK"));

        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("Asia/Kolkata")); // 15:30 IST
        SettingsService settingsService = new SettingsService(new InMemorySettingsRepo(settings), clock);
        videoRepo = new InMemoryVideoRepo();
        postRunRepo = new InMemoryPostRunRepo();
        StorageService storage = new StubStorageService();
        VideoService videoService = new VideoService(videoRepo, storage, clock);
        FfmpegService ffmpegService = new FfmpegService(
                (cmd, t) -> new MediaCommandRunner.CommandResult(0, "", ""),
                new ObjectMapper(),
                new AppProperties("Asia/Kolkata", null, null, null, null,
                        new AppProperties.Media("ffmpeg", "ffprobe", 60, true), null, null)
        );
        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        ProductDraftService productDraftService = new ProductDraftService((p, imgs) -> "{}", loader, new ObjectMapper());
        DraftService draftService = new DraftService(videoRepo, videoService, settingsService, storage, ffmpegService, productDraftService, clock);

        postNowCalled = false;
        reportCalled = false;
        handler = new TelegramUpdateHandler(
                gateway,
                settingsService,
                videoRepo,
                videoService,
                draftService,
                postRunRepo,
                () -> {
                    postNowCalled = true;
                    return "Posted test video now";
                },
                () -> {
                    reportCalled = true;
                    return "Report sent";
                },
                clock
        );
    }

    @Test
    void strangerChatId_isIgnoredSilently() {
        handler.handle(textUpdate(999999L, "/pause"));
        assertFalse(settings.isPaused());
        assertTrue(gateway.messages.isEmpty());
    }

    @Test
    void allOwnerCommands_executeExpectedBehavior() {
        VideoEntity queued = new VideoEntity();
        queued.setId(UUID.randomUUID());
        queued.setStatus(VideoStatus.APPROVED);
        queued.setProductName("Silk Saree");
        queued.setQueuePosition(1);
        queued.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        videoRepo.save(queued);

        PostRunEntity run = new PostRunEntity();
        run.setId(UUID.randomUUID());
        run.setRunDate(LocalDate.of(2026, 12, 1));
        run.setSlot("12:00");
        run.setStatus("SUCCESS");
        run.setCreatedAt(Instant.parse("2026-12-01T06:30:00Z"));
        postRunRepo.latest = run;

        handler.handle(textUpdate(OWNER_CHAT_ID, "/posts 3"));
        assertEquals(3, settings.getPostsPerDay());
        assertEquals(List.of("12:00", "16:30", "21:00"), settings.getPostTimes());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/times 11:00 15:00 19:30"));
        assertEquals(List.of("11:00", "15:00", "19:30"), settings.getPostTimes());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/today 1"));
        assertEquals(1, settings.getTodayOverride());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/brand @nexora_collection_"));
        assertEquals("@nexora_collection_", settings.getBrandHandle());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/pause"));
        assertTrue(settings.isPaused());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/resume"));
        assertFalse(settings.isPaused());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/queue"));
        assertTrue(gateway.messages.getLast().contains("Silk Saree"));

        handler.handle(textUpdate(OWNER_CHAT_ID, "/status"));
        String statusReply = gateway.messages.getLast();
        assertTrue(statusReply.contains("RUNNING"));
        assertTrue(statusReply.contains("SUCCESS"));

        handler.handle(textUpdate(OWNER_CHAT_ID, "/skip"));
        assertEquals(VideoStatus.SKIPPED, videoRepo.findById(queued.getId()).orElseThrow().getStatus());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/postnow"));
        assertTrue(postNowCalled);

        handler.handle(textUpdate(OWNER_CHAT_ID, "/autopost on"));
        assertTrue(settings.isAutoPublish());
        handler.handle(textUpdate(OWNER_CHAT_ID, "/autopost off"));
        assertFalse(settings.isAutoPublish());

        handler.handle(textUpdate(OWNER_CHAT_ID, "/report"));
        assertTrue(reportCalled);
    }

    @Test
    void scheduleCallbacks_toggleAutoPostAndTriggerPostNow() {
        assertFalse(settings.isAutoPublish());

        handler.handle(callbackUpdate(OWNER_CHAT_ID, 300L, "scb1", "sched:autopost:on"));
        assertTrue(settings.isAutoPublish());
        assertTrue(gateway.messages.getLast().contains("Auto Post is now ON"));

        handler.handle(callbackUpdate(OWNER_CHAT_ID, 301L, "scb2", "sched:autopost:off"));
        assertFalse(settings.isAutoPublish());
        assertTrue(gateway.messages.getLast().contains("Auto Post is now OFF"));

        handler.handle(callbackUpdate(OWNER_CHAT_ID, 302L, "scb3", "sched:postnow"));
        assertTrue(postNowCalled);
    }

    @Test
    void draftCallbacks_selectImageApproveAndReject() {
        UUID draftId = UUID.randomUUID();
        VideoEntity draft = new VideoEntity();
        draft.setId(draftId);
        draft.setStorageKey("videos/" + draftId);
        draft.setProductName("Rayon Kurti");
        draft.setStatus(VideoStatus.DRAFT);
        draft.setCreatedAt(Instant.parse("2026-12-01T09:00:00Z"));
        draft.setCandidateImages(List.of(
                new CandidateImage(1.0, "tmp/" + draftId + "_frame_1", "https://cdn/1.jpg"),
                new CandidateImage(2.0, "tmp/" + draftId + "_frame_2", "https://cdn/2.jpg"),
                new CandidateImage(3.0, "tmp/" + draftId + "_frame_3", "https://cdn/3.jpg")
        ));
        videoRepo.save(draft);

        handler.handle(callbackUpdate(OWNER_CHAT_ID, 200L, "cb1", "draft:img:3:" + draftId));
        assertEquals(BigDecimal.valueOf(3.0), videoRepo.findById(draftId).orElseThrow().getImageSecond());
        assertEquals("https://cdn/3.jpg", videoRepo.findById(draftId).orElseThrow().getImageUrl());

        handler.handle(callbackUpdate(OWNER_CHAT_ID, 200L, "cb2", "draft:approve:" + draftId));
        VideoEntity approved = videoRepo.findById(draftId).orElseThrow();
        assertEquals(VideoStatus.APPROVED, approved.getStatus());
        assertEquals(1, approved.getQueuePosition());
        assertEquals(List.of(200L), gateway.clearedMessageIds);

        UUID rejectId = UUID.randomUUID();
        VideoEntity toReject = new VideoEntity();
        toReject.setId(rejectId);
        toReject.setStorageKey("videos/" + rejectId);
        toReject.setStatus(VideoStatus.DRAFT);
        toReject.setCreatedAt(Instant.parse("2026-12-01T09:05:00Z"));
        videoRepo.save(toReject);

        handler.handle(callbackUpdate(OWNER_CHAT_ID, 201L, "cb3", "draft:reject:" + rejectId));
        assertEquals(VideoStatus.REJECTED, videoRepo.findById(rejectId).orElseThrow().getStatus());
    }

    private TelegramUpdate textUpdate(long chatId, String text) {
        return new TelegramUpdate(1L, new TelegramMessage(10L, new TelegramChat(chatId, "private"), text), null);
    }

    private TelegramUpdate callbackUpdate(long chatId, long msgId, String callbackId, String data) {
        return new TelegramUpdate(
                2L,
                null,
                new TelegramCallbackQuery(callbackId, new TelegramUser(chatId),
                        new TelegramMessage(msgId, new TelegramChat(chatId, "private"), null), data)
        );
    }

    private static class StubStorageService implements StorageService {
        @Override public String provider() { return "cloudinary"; }
        @Override public DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType) { return null; }
        @Override public StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType) {
            return new StorageUploadResult(folder + "/" + publicId, "https://cdn/" + folder + "/" + publicId + ".jpg");
        }
        @Override public String getPublicUrl(String storageKey, StorageResourceType resourceType) { return "https://cdn/" + storageKey; }
        @Override public void download(String keyOrUrl, Path dest, StorageResourceType resourceType) {
            try { Files.writeString(dest, "img"); } catch (IOException ignored) {}
        }
        @Override public void delete(String key, StorageResourceType resourceType, boolean invalidate) {}
        @Override public List<StorageObjectSummary> listOlderThan(String prefix, Instant olderThan, StorageResourceType resourceType) { return List.of(); }
    }

    private static class InMemoryPostRunRepo implements PostRunRepository {
        PostRunEntity latest;
        @Override public Optional<PostRunEntity> findFirstByOrderByCreatedAtDesc() { return Optional.ofNullable(latest); }
        @Override public boolean existsByRunDateAndSlot(LocalDate runDate, String slot) { return false; }
        @Override public Optional<PostRunEntity> findByRunDateAndSlot(LocalDate runDate, String slot) { return Optional.empty(); }
        @Override public List<PostRunEntity> findByVideoId(UUID videoId) { return List.of(); }
        @Override public void flush() {}
        @Override public <S extends PostRunEntity> S saveAndFlush(S e) { return e; }
        @Override public <S extends PostRunEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<PostRunEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public PostRunEntity getOne(UUID id) { return latest; }
        @Override @Deprecated @SuppressWarnings("deprecation") public PostRunEntity getById(UUID id) { return latest; }
        @Override public PostRunEntity getReferenceById(UUID id) { return latest; }
        @Override public <S extends PostRunEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends PostRunEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
        @Override public <S extends PostRunEntity> S save(S e) { return e; }
        @Override public <S extends PostRunEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public Optional<PostRunEntity> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public List<PostRunEntity> findAll() { return List.of(); }
        @Override public List<PostRunEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public long count() { return 0; }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(PostRunEntity e) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends PostRunEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<PostRunEntity> findAll(Sort sort) { return List.of(); }
        @Override public Page<PostRunEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends PostRunEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends PostRunEntity> Page<S> findAll(Example<S> example, Pageable p) { return Page.empty(); }
        @Override public <S extends PostRunEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends PostRunEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends PostRunEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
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
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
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
        @Override public List<SettingsEntity> findAll(Sort sort) { return findAll(); }
        @Override public Page<SettingsEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends SettingsEntity> Page<S> findAll(Example<S> example, Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends SettingsEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends SettingsEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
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
        @Override public Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus status) { return Optional.empty(); }
        @Override public long countByStatus(VideoStatus status) {
            return store.values().stream().filter(v -> v.getStatus() == status).count();
        }
        @Override public Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable pageable) { return Page.empty(); }
        @Override public <S extends VideoEntity> S save(S entity) { store.put(entity.getId(), entity); return entity; }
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
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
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
        @Override public List<VideoEntity> findAll(Sort sort) { return findAll(); }
        @Override public Page<VideoEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends VideoEntity> Page<S> findAll(Example<S> example, Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends VideoEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends VideoEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }
}
