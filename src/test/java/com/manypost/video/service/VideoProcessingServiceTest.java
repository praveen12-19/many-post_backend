package com.manypost.video.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.media.FfmpegService;
import com.manypost.media.MediaCommandRunner;
import com.manypost.product.service.DraftService;
import com.manypost.product.service.ProductDraftService;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import com.manypost.settings.service.SettingsService;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;

class VideoProcessingServiceTest {

    private static final AppProperties TEST_PROPS = new AppProperties(
            "Asia/Kolkata", null, null, null, null,
            new AppProperties.Media("ffmpeg", "ffprobe", 60, true),
            null,
            null
    );

    @Test
    void processVideo_extractsFramesCallsAiAndTransitionsToDraft() {
        VideoServiceTest.FakeVideoRepository videoRepo = new VideoServiceTest.FakeVideoRepository();
        UUID id = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(id);
        video.setStorageKey("videos/" + id);
        video.setPublicUrl("https://res.cloudinary.com/demo/video/upload/videos/" + id + ".mp4");
        video.setAffiliateLink("https://meesho.com/1");
        video.setStatus(VideoStatus.UPLOADED);
        video.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        videoRepo.save(video);

        StorageService stubStorage = new StubProcessingStorage();
        String ffprobeJson = """
                {
                  "streams": [{ "codec_type": "video", "width": 1080, "height": 1920 }],
                  "format": { "duration": "14.2" }
                }
                """;

        FfmpegService ffmpegService = new FfmpegService(
                (cmd, timeout) -> {
                    if (cmd.contains("ffprobe")) {
                        return new MediaCommandRunner.CommandResult(0, ffprobeJson, "");
                    }
                    try {
                        Files.writeString(Path.of(cmd.getLast()), "fake-jpg");
                    } catch (Exception ignored) {}
                    return new MediaCommandRunner.CommandResult(0, "", "");
                },
                new ObjectMapper(),
                TEST_PROPS
        );

        SettingsEntity settings = new SettingsEntity();
        settings.setId(1);
        settings.setImageSecond(BigDecimal.valueOf(2.0));
        settings.setCategories(List.of("Kurtis", "Sarees"));
        settings.setGenders(List.of("Women", "Men"));
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T08:00:00Z"), ZoneId.of("Asia/Kolkata"));
        SettingsService settingsService = new SettingsService(new StubSettingsRepo(settings), clock);

        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        ProductDraftService productDraftService = new ProductDraftService(
                (prompt, images) -> """
                        {
                          "productName": "Printed Cotton Kurti",
                          "category": "Kurtis",
                          "gender": "Women",
                          "description": "Printed kurti shown in video. Clean everyday fit."
                        }
                        """,
                loader,
                new ObjectMapper()
        );

        VideoService videoService = new VideoService(videoRepo, stubStorage, clock);
        DraftService draftService = new DraftService(videoRepo, videoService, settingsService, stubStorage, ffmpegService, productDraftService, clock);
        VideoProcessingService service = new VideoProcessingService(
                videoRepo, stubStorage, ffmpegService, settingsService, productDraftService, draftService, noopNotifier()
        );
        service.processVideo(id);

        VideoEntity updated = videoRepo.findById(id).orElseThrow();
        assertEquals(VideoStatus.DRAFT, updated.getStatus());
        assertEquals("Printed Cotton Kurti", updated.getProductName());
        assertEquals("Kurtis", updated.getCategory());
        assertEquals("Women", updated.getGender());
        assertFalse(updated.isNeedsReview());
        assertEquals(new BigDecimal("14.2"), updated.getDurationSec());
        assertEquals(3, updated.getCandidateImages().size());
        assertEquals("tmp/" + id + "_frame_2", updated.getImageKey());
        assertNull(updated.getErrorMessage());
    }

    @Test
    void processVideo_marksFailedOnInvalidProbe() {
        VideoServiceTest.FakeVideoRepository videoRepo = new VideoServiceTest.FakeVideoRepository();
        UUID id = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(id);
        video.setStorageKey("videos/" + id);
        video.setAffiliateLink("https://meesho.com/1");
        video.setStatus(VideoStatus.UPLOADED);
        video.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        videoRepo.save(video);

        StorageService stubStorage = new StubProcessingStorage();
        String horizontalJson = """
                {
                  "streams": [{ "codec_type": "video", "width": 1920, "height": 1080 }],
                  "format": { "duration": "14.2" }
                }
                """;
        FfmpegService ffmpegService = new FfmpegService(
                (cmd, timeout) -> new MediaCommandRunner.CommandResult(0, horizontalJson, ""),
                new ObjectMapper(),
                TEST_PROPS
        );
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T08:00:00Z"), ZoneId.of("Asia/Kolkata"));
        SettingsService settingsService = new SettingsService(new StubSettingsRepo(new SettingsEntity()), clock);
        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        ProductDraftService productDraftService = new ProductDraftService((p, imgs) -> "{}", loader, new ObjectMapper());
        VideoService videoService = new VideoService(videoRepo, stubStorage, clock);
        DraftService draftService = new DraftService(videoRepo, videoService, settingsService, stubStorage, ffmpegService, productDraftService, clock);

        VideoProcessingService service = new VideoProcessingService(
                videoRepo, stubStorage, ffmpegService, settingsService, productDraftService, draftService, noopNotifier()
        );
        service.processVideo(id);

        VideoEntity updated = videoRepo.findById(id).orElseThrow();
        assertEquals(VideoStatus.FAILED, updated.getStatus());
        assertNotNull(updated.getErrorMessage());
    }

    @Test
    void processVideo_keepsVideoInDraftWhenAutoPublishOnButAssignedSlotWithin30Mins() {
        VideoServiceTest.FakeVideoRepository videoRepo = new VideoServiceTest.FakeVideoRepository();
        UUID id = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(id);
        video.setStorageKey("videos/" + id);
        video.setPublicUrl("https://res.cloudinary.com/demo/video/upload/videos/" + id + ".mp4");
        video.setAffiliateLink("https://meesho.com/1");
        video.setStatus(VideoStatus.UPLOADED);
        video.setCreatedAt(Instant.parse("2026-12-02T14:15:00Z")); // 19:45 IST
        videoRepo.save(video);

        StorageService stubStorage = new StubProcessingStorage();
        String ffprobeJson = """
                {
                  "streams": [{ "codec_type": "video", "width": 1080, "height": 1920 }],
                  "format": { "duration": "14.2" }
                }
                """;
        FfmpegService ffmpegService = new FfmpegService(
                (cmd, timeout) -> {
                    if (cmd.contains("ffprobe")) {
                        return new MediaCommandRunner.CommandResult(0, ffprobeJson, "");
                    }
                    try {
                        Files.writeString(Path.of(cmd.getLast()), "fake-jpg");
                    } catch (Exception ignored) {}
                    return new MediaCommandRunner.CommandResult(0, "", "");
                },
                new ObjectMapper(),
                TEST_PROPS
        );

        SettingsEntity settings = new SettingsEntity();
        settings.setId(1);
        settings.setAutoPublish(true);
        settings.setPostTimes(List.of("20:00"));
        settings.setImageSecond(BigDecimal.valueOf(2.0));
        settings.setCategories(List.of("Kurtis", "Sarees"));
        settings.setGenders(List.of("Women", "Men"));
        // 19:45 IST (only 15 mins before 20:00 IST allocated slot -> < 30 mins!)
        Clock clock = Clock.fixed(Instant.parse("2026-12-02T14:15:00Z"), ZoneId.of("Asia/Kolkata"));
        SettingsService settingsService = new SettingsService(new StubSettingsRepo(settings), clock);

        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        ProductDraftService productDraftService = new ProductDraftService(
                (prompt, images) -> """
                        {
                          "productName": "Printed Cotton Kurti",
                          "category": "Kurtis",
                          "gender": "Women",
                          "description": "Printed kurti shown in video. Clean everyday fit."
                        }
                        """,
                loader,
                new ObjectMapper()
        );

        VideoService videoService = new VideoService(videoRepo, stubStorage, clock);
        DraftService draftService = new DraftService(videoRepo, videoService, settingsService, stubStorage, ffmpegService, productDraftService, clock);
        VideoProcessingService service = new VideoProcessingService(
                videoRepo, stubStorage, ffmpegService, settingsService, productDraftService, draftService, noopNotifier(), null, clock
        );
        service.processVideo(id);

        VideoEntity updated = videoRepo.findById(id).orElseThrow();
        assertEquals(VideoStatus.DRAFT, updated.getStatus());
    }

    private Notifier noopNotifier() {
        return new Notifier(new TelegramGateway() {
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
    }

    private static class StubProcessingStorage implements StorageService {
        @Override public String provider() { return "cloudinary"; }
        @Override public DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType) { return null; }

        @Override
        public StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType) {
            String key = folder + "/" + publicId;
            return new StorageUploadResult(key, "https://res.cloudinary.com/demo/image/upload/" + key + ".jpg");
        }

        @Override public String getPublicUrl(String storageKey, StorageResourceType resourceType) { return null; }

        @Override
        public void download(String storageKeyOrUrl, Path targetPath, StorageResourceType resourceType) {
            try {
                Files.writeString(targetPath, "fake-video");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }

        @Override public void delete(String storageKey, StorageResourceType resourceType, boolean invalidate) {}
        @Override public List<StorageObjectSummary> listOlderThan(String prefix, Instant cutoff, StorageResourceType resourceType) { return List.of(); }
    }

    private static class StubSettingsRepo implements SettingsRepository {
        private final SettingsEntity entity;
        StubSettingsRepo(SettingsEntity entity) { this.entity = entity; }
        @Override public Optional<SettingsEntity> findById(Integer id) { return Optional.of(entity); }
        @Override public <S extends SettingsEntity> S save(S e) { return e; }
        @Override public void flush() {}
        @Override public <S extends SettingsEntity> S saveAndFlush(S e) { return e; }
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
        @Override public List<SettingsEntity> findAll() { return List.of(); }
        @Override public List<SettingsEntity> findAllById(Iterable<Integer> ids) { return List.of(); }
        @Override public boolean existsById(Integer id) { return true; }
        @Override public long count() { return 1; }
        @Override public void deleteById(Integer id) {}
        @Override public void delete(SettingsEntity e) {}
        @Override public void deleteAllById(Iterable<? extends Integer> ids) {}
        @Override public void deleteAll(Iterable<? extends SettingsEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<SettingsEntity> findAll(Sort sort) { return List.of(); }
        @Override public Page<SettingsEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends SettingsEntity> Page<S> findAll(Example<S> example, Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends SettingsEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends SettingsEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }
}
