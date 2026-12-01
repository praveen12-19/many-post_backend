package com.manypost.product.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.media.FfmpegService;
import com.manypost.media.MediaCommandRunner;
import com.manypost.product.dto.ApproveDraftRequest;
import com.manypost.product.dto.UpdateDraftRequest;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import com.manypost.settings.service.SettingsService;
import com.manypost.storage.DirectUploadParams;
import com.manypost.storage.StorageObjectSummary;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.storage.StorageUploadResult;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import com.manypost.video.service.VideoService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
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

class DraftServiceTest {

    private Clock clock;
    private InMemoryVideoRepo videoRepo;
    private RecordingStorage storage;
    private DraftService draftService;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("Asia/Kolkata"));
        videoRepo = new InMemoryVideoRepo();
        storage = new RecordingStorage();

        SettingsEntity settings = new SettingsEntity();
        settings.setId(1);
        settings.setCategories(List.of("Kurtis", "Sarees"));
        settings.setGenders(List.of("Women", "Men"));
        SettingsService settingsService = new SettingsService(new StubSettingsRepo(settings), clock);

        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        ProductDraftService productDraftService = new ProductDraftService(
                (p, imgs) -> """
                        {
                          "productName": "Regenerated Silk Saree",
                          "category": "Sarees",
                          "gender": "Women",
                          "description": "Elegant saree shown in the video."
                        }
                        """,
                loader,
                new ObjectMapper()
        );

        FfmpegService ffmpegService = new FfmpegService(
                (cmd, timeout) -> {
                    try {
                        Files.writeString(Path.of(cmd.getLast()), "frame");
                    } catch (Exception ignored) {}
                    return new MediaCommandRunner.CommandResult(0, "", "");
                },
                new ObjectMapper(),
                new AppProperties("Asia/Kolkata", null, null, null, null,
                        new AppProperties.Media("ffmpeg", "ffprobe", 60, true), null, null)
        );

        VideoService videoService = new VideoService(videoRepo, storage, clock);
        draftService = new DraftService(videoRepo, videoService, settingsService, storage, ffmpegService, productDraftService, clock);
    }

    @Test
    void updateAndApproveDraft_promotesChosenImageToProductsAndCleansTmp() {
        UUID id = UUID.randomUUID();
        VideoEntity draft = new VideoEntity();
        draft.setId(id);
        draft.setStorageKey("videos/" + id);
        draft.setPublicUrl("https://res.cloudinary.com/demo/video/upload/videos/" + id + ".mp4");
        draft.setAffiliateLink("https://meesho.com/1");
        draft.setStatus(VideoStatus.DRAFT);
        draft.setNeedsReview(true);
        draft.setDurationSec(BigDecimal.valueOf(15.0));
        draft.setCandidateImages(List.of(
                new CandidateImage(1.0, "tmp/" + id + "_frame_1", "https://res.cloudinary.com/demo/image/upload/tmp/" + id + "_frame_1.jpg"),
                new CandidateImage(2.0, "tmp/" + id + "_frame_2", "https://res.cloudinary.com/demo/image/upload/tmp/" + id + "_frame_2.jpg"),
                new CandidateImage(3.0, "tmp/" + id + "_frame_3", "https://res.cloudinary.com/demo/image/upload/tmp/" + id + "_frame_3.jpg")
        ));
        draft.setImageKey("tmp/" + id + "_frame_2");
        draft.setImageUrl("https://res.cloudinary.com/demo/image/upload/tmp/" + id + "_frame_2.jpg");
        draft.setImageSecond(BigDecimal.valueOf(2.0));
        draft.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        videoRepo.save(draft);

        VideoResponse edited = draftService.updateDraft(id, new UpdateDraftRequest(
                "Cotton Kurti", "Kurtis", "Women", "Soft cotton kurti.", "https://meesho.com/1", "Note", BigDecimal.valueOf(3.0)
        ));
        assertFalse(edited.needsReview());
        assertEquals("tmp/" + id + "_frame_3", edited.imageKey());

        VideoResponse approved = draftService.approveDraft(id, new ApproveDraftRequest(BigDecimal.valueOf(1.0)));
        assertEquals(VideoStatus.APPROVED, approved.status());
        assertEquals(1, approved.queuePosition());
        assertEquals("products/" + id, approved.imageKey());
        assertNotNull(approved.approvedAt());
        assertEquals(3, storage.deletedKeys.size());
        assertTrue(storage.deletedKeys.contains("tmp/" + id + "_frame_1"));
    }

    @Test
    void regenerateAndRejectDraft_workAsExpected() {
        UUID id = UUID.randomUUID();
        VideoEntity draft = new VideoEntity();
        draft.setId(id);
        draft.setStorageKey("videos/" + id);
        draft.setPublicUrl("https://res.cloudinary.com/demo/video/upload/videos/" + id + ".mp4");
        draft.setAffiliateLink("https://meesho.com/2");
        draft.setStatus(VideoStatus.DRAFT);
        draft.setDurationSec(BigDecimal.valueOf(18.0));
        draft.setCandidateImages(List.of(new CandidateImage(1.0, "tmp/x", "https://example.com/x.jpg")));
        draft.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        videoRepo.save(draft);

        VideoResponse regen = draftService.regenerateDraft(id);
        assertEquals("Regenerated Silk Saree", regen.productName());
        assertEquals("Sarees", regen.category());
        assertFalse(regen.needsReview());

        VideoResponse rejected = draftService.rejectDraft(id);
        assertEquals(VideoStatus.REJECTED, rejected.status());
        assertTrue(storage.deletedKeys.contains("videos/" + id));
        assertTrue(storage.deletedKeys.contains("tmp/x"));
    }

    private static class RecordingStorage implements StorageService {
        final List<String> deletedKeys = new ArrayList<>();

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
            try { Files.writeString(targetPath, "bytes"); } catch (Exception ex) { throw new RuntimeException(ex); }
        }

        @Override public void delete(String storageKey, StorageResourceType resourceType, boolean invalidate) { deletedKeys.add(storageKey); }
        @Override public List<StorageObjectSummary> listOlderThan(String prefix, Instant cutoff, StorageResourceType resourceType) { return List.of(); }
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
