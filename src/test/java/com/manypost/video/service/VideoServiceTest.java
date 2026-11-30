package com.manypost.video.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.manypost.common.domain.VideoStatus;
import com.manypost.common.exception.ValidationException;
import com.manypost.storage.DirectUploadParams;
import com.manypost.storage.StorageLimits;
import com.manypost.storage.StorageObjectSummary;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.storage.StorageUploadResult;
import com.manypost.video.dto.RegisterVideoRequest;
import com.manypost.video.dto.UploadSignatureRequest;
import com.manypost.video.dto.UploadSignatureResponse;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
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

class VideoServiceTest {

    private MockStorageService storageService;
    private FakeVideoRepository videoRepository;
    private VideoService videoService;

    @BeforeEach
    void setUp() {
        storageService = new MockStorageService();
        videoRepository = new FakeVideoRepository();
        Clock clock = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneId.of("UTC"));
        videoService = new VideoService(videoRepository, storageService, clock);
    }

    @Test
    void createUploadSignature_returnsSignedUploadParams() {
        UploadSignatureResponse response = videoService.createUploadSignature(
                new UploadSignatureRequest("kurti.mp4", "video/mp4", 15_000_000L)
        );

        assertEquals("cloudinary", response.provider());
        assertEquals("demo-cloud", response.cloudName());
        assertEquals("demo-key", response.apiKey());
        assertEquals("videos", response.folder());
        assertNotNull(response.publicId());
        assertEquals("signed-abc", response.signature());
        assertEquals("https://api.cloudinary.com/v1_1/demo-cloud/video/upload", response.uploadUrl());
    }

    @Test
    void createUploadSignature_rejectsOversizedVideoAndInvalidContentType() {
        ValidationException sizeEx = assertThrows(ValidationException.class, () ->
                videoService.createUploadSignature(
                        new UploadSignatureRequest("big.mp4", "video/mp4", StorageLimits.MAX_VIDEO_BYTES + 1)
                ));
        assertTrue(sizeEx.getMessage().contains("100 MB"));

        ValidationException typeEx = assertThrows(ValidationException.class, () ->
                videoService.createUploadSignature(
                        new UploadSignatureRequest("clip.webm", "video/webm", 5_000_000L)
                ));
        assertTrue(typeEx.getMessage().contains("Unsupported video content type"));
    }

    @Test
    void registerVideo_storesPublicIdAndPlainSecureUrl() {
        VideoResponse response = videoService.registerVideo(new RegisterVideoRequest(
                "videos/vid-1",
                "https://res.cloudinary.com/demo-cloud/video/upload/v123/videos/vid-1.mp4",
                "https://meesho.com/item/123",
                "Festive kurti",
                12_000_000L
        ));

        assertEquals("videos/vid-1", response.storageKey());
        assertEquals("https://res.cloudinary.com/demo-cloud/video/upload/v123/videos/vid-1.mp4", response.publicUrl());
        assertEquals(VideoStatus.UPLOADED, response.status());
        assertEquals(1, videoRepository.store.size());
    }

    @Test
    void registerVideo_derivesDirectUrlWhenOmittedAndRejectsInvalidFolder() {
        VideoResponse response = videoService.registerVideo(new RegisterVideoRequest(
                "videos/vid-2",
                null,
                "https://meesho.com/item/456",
                null,
                null
        ));

        assertEquals("https://res.cloudinary.com/demo-cloud/video/upload/videos/vid-2.mp4", response.publicUrl());

        assertThrows(ValidationException.class, () ->
                videoService.registerVideo(new RegisterVideoRequest(
                        "products/img-1",
                        null,
                        "https://meesho.com/item/789",
                        null,
                        null
                )));
    }

    static class MockStorageService implements StorageService {
        @Override
        public String provider() {
            return "cloudinary";
        }

        @Override
        public DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType) {
            return new DirectUploadParams(
                    "cloudinary",
                    "demo-cloud",
                    "demo-key",
                    1732968000L,
                    "signed-abc",
                    folder,
                    publicId,
                    "https://api.cloudinary.com/v1_1/demo-cloud/video/upload"
            );
        }

        @Override
        public StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType) {
            String key = folder + "/" + publicId;
            return new StorageUploadResult(key, getPublicUrl(key, resourceType));
        }

        @Override
        public String getPublicUrl(String storageKey, StorageResourceType resourceType) {
            return "https://res.cloudinary.com/demo-cloud/video/upload/" + storageKey + ".mp4";
        }

        @Override
        public void download(String storageKeyOrUrl, Path targetPath, StorageResourceType resourceType) {}

        @Override
        public void delete(String storageKey, StorageResourceType resourceType, boolean invalidate) {}

        @Override
        public List<StorageObjectSummary> listOlderThan(String prefix, Instant cutoff, StorageResourceType resourceType) {
            return List.of();
        }
    }

    static class FakeVideoRepository implements VideoRepository {
        final Map<UUID, VideoEntity> store = new HashMap<>();

        @Override
        public List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(VideoStatus status, Instant cutoff) {
            return store.values().stream()
                    .filter(v -> v.getStatus() == status && v.getPostedAt() != null
                            && v.getPostedAt().isBefore(cutoff) && v.getVideoDeletedAt() == null)
                    .toList();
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
