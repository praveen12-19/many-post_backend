package com.manypost.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;

class StorageCleanupJobTest {

    @Test
    void runCleanup_deletesExpiredVideosWithInvalidateAndDeletesOldTmpFilesOnly() {
        Instant now = Instant.parse("2026-11-30T12:00:00Z");
        Clock clock = Clock.fixed(now, ZoneId.of("UTC"));
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null,
                new AppProperties.Storage("cloudinary", 2, null, null),
                null,
                null,
                null
        );

        RecordingStorageService storageService = new RecordingStorageService(now);
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();

        VideoEntity expiredVideo = new VideoEntity();
        expiredVideo.setId(UUID.randomUUID());
        expiredVideo.setStorageKey("videos/old-video");
        expiredVideo.setImageKey("products/keep-me");
        expiredVideo.setAffiliateLink("https://meesho.com/1");
        expiredVideo.setStatus(VideoStatus.POSTED);
        expiredVideo.setCreatedAt(now.minus(5, ChronoUnit.DAYS));
        expiredVideo.setPostedAt(now.minus(3, ChronoUnit.DAYS));
        videoRepo.save(expiredVideo);

        VideoEntity recentVideo = new VideoEntity();
        recentVideo.setId(UUID.randomUUID());
        recentVideo.setStorageKey("videos/recent-video");
        recentVideo.setImageKey("products/keep-me-2");
        recentVideo.setAffiliateLink("https://meesho.com/2");
        recentVideo.setStatus(VideoStatus.POSTED);
        recentVideo.setCreatedAt(now.minus(1, ChronoUnit.DAYS));
        recentVideo.setPostedAt(now.minus(1, ChronoUnit.DAYS));
        videoRepo.save(recentVideo);

        StorageCleanupJob job = new StorageCleanupJob(videoRepo, storageService, props, clock);
        job.runCleanup();

        assertNotNull(expiredVideo.getVideoDeletedAt());
        assertNull(recentVideo.getVideoDeletedAt());

        assertEquals(2, storageService.deletes.size());
        assertTrue(storageService.deletes.contains(new DeletedCall("videos/old-video", StorageResourceType.VIDEO, true)));
        assertTrue(storageService.deletes.contains(new DeletedCall("tmp/frame-old", StorageResourceType.IMAGE, true)));
    }

    record DeletedCall(String key, StorageResourceType type, boolean invalidate) {}

    private static class RecordingStorageService implements StorageService {
        private final Instant now;
        final List<DeletedCall> deletes = new ArrayList<>();

        RecordingStorageService(Instant now) {
            this.now = now;
        }

        @Override public String provider() { return "cloudinary"; }
        @Override public DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType) { return null; }
        @Override public StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType) { return null; }
        @Override public String getPublicUrl(String storageKey, StorageResourceType resourceType) { return null; }
        @Override public void download(String storageKeyOrUrl, Path targetPath, StorageResourceType resourceType) {}

        @Override
        public void delete(String storageKey, StorageResourceType resourceType, boolean invalidate) {
            deletes.add(new DeletedCall(storageKey, resourceType, invalidate));
        }

        @Override
        public List<StorageObjectSummary> listOlderThan(String prefix, Instant cutoff, StorageResourceType resourceType) {
            if ("tmp".equals(prefix) && resourceType == StorageResourceType.IMAGE) {
                return List.of(new StorageObjectSummary("tmp/frame-old", now.minus(2, ChronoUnit.DAYS)));
            }
            return List.of();
        }
    }

    private static class InMemoryVideoRepo implements VideoRepository {
        final Map<UUID, VideoEntity> store = new HashMap<>();

        @Override
        public List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(VideoStatus status, Instant cutoff) {
            return store.values().stream()
                    .filter(v -> v.getStatus() == status && v.getPostedAt() != null
                            && v.getPostedAt().isBefore(cutoff) && v.getVideoDeletedAt() == null)
                    .toList();
        }

        @Override
        public Page<VideoEntity> findByStatusOrderByCreatedAtDesc(VideoStatus status, Pageable pageable) {
            return Page.empty();
        }

        @Override
        public Page<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status, Pageable pageable) {
            return Page.empty();
        }

        @Override
        public List<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status) {
            return List.of();
        }

        @Override
        public java.util.Optional<VideoEntity> findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status) {
            return java.util.Optional.empty();
        }

        @Override
        public java.util.Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus status) {
            return java.util.Optional.empty();
        }

        @Override
        public long countByStatus(VideoStatus status) {
            return 0;
        }

        @Override
        public Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable pageable) {
            return Page.empty();
        }

        @Override
        public <S extends VideoEntity> S save(S entity) {
            store.put(entity.getId(), entity);
            return entity;
        }

        @Override public void flush() {}
        @Override public <S extends VideoEntity> S saveAndFlush(S entity) { return save(entity); }
        @Override public <S extends VideoEntity> List<S> saveAllAndFlush(Iterable<S> entities) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<VideoEntity> entities) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> uuids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public VideoEntity getOne(UUID id) { return store.get(id); }
        @Override @Deprecated @SuppressWarnings("deprecation") public VideoEntity getById(UUID id) { return store.get(id); }
        @Override public VideoEntity getReferenceById(UUID id) { return store.get(id); }
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
        @Override public <S extends VideoEntity> List<S> saveAll(Iterable<S> entities) { return List.of(); }
        @Override public List<VideoEntity> findAll() { return List.copyOf(store.values()); }
        @Override public List<VideoEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public Optional<VideoEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
        @Override public boolean existsById(UUID id) { return store.containsKey(id); }
        @Override public long count() { return store.size(); }
        @Override public void deleteById(UUID id) { store.remove(id); }
        @Override public void delete(VideoEntity entity) { store.remove(entity.getId()); }
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends VideoEntity> entities) {}
        @Override public void deleteAll() { store.clear(); }
        @Override public List<VideoEntity> findAll(Sort sort) { return findAll(); }
        @Override public Page<VideoEntity> findAll(Pageable pageable) { return Page.empty(); }
        @Override public <S extends VideoEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends VideoEntity> Page<S> findAll(Example<S> example, Pageable pageable) { return Page.empty(); }
        @Override public <S extends VideoEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends VideoEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends VideoEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { return null; }
    }
}
