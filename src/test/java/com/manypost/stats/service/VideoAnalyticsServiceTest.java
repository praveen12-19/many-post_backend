package com.manypost.stats.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.common.domain.VideoStatus;
import com.manypost.common.exception.NotFoundException;
import com.manypost.stats.dto.VideoAnalyticsResponse;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.entity.PostStatEntity;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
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

class VideoAnalyticsServiceTest {

    @Test
    void getVideoAnalytics_returnsAllThreePlatformsWithTotalsAndLatestStats() {
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();
        InMemoryPostRepo postRepo = new InMemoryPostRepo();
        InMemoryStatRepo statRepo = new InMemoryStatRepo();

        UUID videoId = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(videoId);
        video.setStorageKey("videos/v1");
        video.setPublicUrl("https://res.cloudinary.com/demo/video/upload/videos/v1.mp4");
        video.setAffiliateLink("https://meesho.com/1");
        video.setProductName("Cotton Kurti");
        video.setStatus(VideoStatus.POSTED);
        video.setCreatedAt(Instant.parse("2026-12-01T06:00:00Z"));
        videoRepo.save(video);

        PostEntity ytPost = new PostEntity();
        ytPost.setId(UUID.randomUUID());
        ytPost.setVideoId(videoId);
        ytPost.setPlatform(Platform.YOUTUBE);
        ytPost.setStatus(PostStatus.PUBLISHED);
        ytPost.setPostUrl("https://youtube.com/shorts/abc");
        ytPost.setPublishedAt(Instant.parse("2026-12-01T07:00:00Z"));
        postRepo.save(ytPost);

        PostEntity igPost = new PostEntity();
        igPost.setId(UUID.randomUUID());
        igPost.setVideoId(videoId);
        igPost.setPlatform(Platform.INSTAGRAM);
        igPost.setStatus(PostStatus.PUBLISHED);
        postRepo.save(igPost);

        PostStatEntity ytStat = new PostStatEntity();
        ytStat.setId(UUID.randomUUID());
        ytStat.setPostId(ytPost.getId());
        ytStat.setCollectedAt(Instant.parse("2026-12-01T08:00:00Z"));
        ytStat.setViews(640L);
        ytStat.setLikes(40L);
        ytStat.setComments(5L);
        ytStat.setSubscribersGained(3);
        statRepo.save(ytStat);

        PostStatEntity igStat = new PostStatEntity();
        igStat.setId(UUID.randomUUID());
        igStat.setPostId(igPost.getId());
        igStat.setCollectedAt(Instant.parse("2026-12-01T08:00:00Z"));
        igStat.setViews(1200L);
        igStat.setLikes(85L);
        igStat.setComments(12L);
        statRepo.save(igStat);

        VideoAnalyticsService service = new VideoAnalyticsService(videoRepo, postRepo, statRepo);
        VideoAnalyticsResponse response = service.getVideoAnalytics(videoId);

        assertEquals(1840L, response.totalViews());
        assertEquals(125L, response.totalLikes());
        assertEquals(17L, response.totalComments());
        assertEquals(3, response.platforms().size());

        assertEquals(Platform.YOUTUBE, response.platforms().get(0).platform());
        assertEquals(640L, response.platforms().get(0).views());
        assertEquals("PUBLISHED", response.platforms().get(0).postStatus());

        assertEquals(Platform.INSTAGRAM, response.platforms().get(1).platform());
        assertEquals(1200L, response.platforms().get(1).views());

        assertEquals(Platform.FACEBOOK, response.platforms().get(2).platform());
        assertEquals("NOT_POSTED", response.platforms().get(2).postStatus());
        assertEquals(0L, response.platforms().get(2).views());

        var overview = service.getAllVideosOverview();
        assertEquals(1, overview.size());
        assertEquals(videoId, overview.getFirst().videoId());
        assertEquals(1840L, overview.getFirst().totalViews());
        assertEquals(125L, overview.getFirst().totalLikes());
        assertEquals(3, overview.getFirst().platforms().size());
    }

    @Test
    void getVideoAnalytics_throwsWhenVideoMissing() {
        VideoAnalyticsService service = new VideoAnalyticsService(
                new InMemoryVideoRepo(), new InMemoryPostRepo(), new InMemoryStatRepo()
        );
        assertThrows(NotFoundException.class, () -> service.getVideoAnalytics(UUID.randomUUID()));
    }

    private static class InMemoryVideoRepo implements VideoRepository {
        final Map<UUID, VideoEntity> store = new HashMap<>();

        @Override public List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(VideoStatus status, Instant cutoff) { return List.of(); }
        @Override public Page<VideoEntity> findByStatusOrderByCreatedAtDesc(VideoStatus status, Pageable pageable) { return Page.empty(); }
        @Override public Page<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status, Pageable pageable) { return Page.empty(); }
        @Override public List<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status) { return List.of(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status) { return Optional.empty(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus status) { return Optional.empty(); }
        @Override public long countByStatus(VideoStatus status) { return 0; }
        @Override public Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable pageable) { return Page.empty(); }
        @Override public <S extends VideoEntity> S save(S entity) { store.put(entity.getId(), entity); return entity; }
        @Override public Optional<VideoEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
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
        @Override public boolean existsById(UUID id) { return store.containsKey(id); }
        @Override public long count() { return store.size(); }
        @Override public void deleteById(UUID id) { store.remove(id); }
        @Override public void delete(VideoEntity entity) { store.remove(entity.getId()); }
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends VideoEntity> entities) {}
        @Override public void deleteAll() { store.clear(); }
        @Override public List<VideoEntity> findAll(Sort sort) { return List.of(); }
        @Override public Page<VideoEntity> findAll(Pageable pageable) { return Page.empty(); }
        @Override public <S extends VideoEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends VideoEntity> Page<S> findAll(Example<S> example, Pageable pageable) { return Page.empty(); }
        @Override public <S extends VideoEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends VideoEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends VideoEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { return null; }
    }

    private static class InMemoryPostRepo implements PostRepository {
        final List<PostEntity> list = new ArrayList<>();

        @Override public List<PostEntity> findByVideoId(UUID videoId) {
            return list.stream().filter(p -> p.getVideoId().equals(videoId)).toList();
        }
        @Override public Optional<PostEntity> findByVideoIdAndPlatform(UUID videoId, Platform platform) {
            return list.stream().filter(p -> p.getVideoId().equals(videoId) && p.getPlatform() == platform).findFirst();
        }
        @Override public Page<PostEntity> findAllByOrderByPublishedAtDesc(Pageable pageable) { return Page.empty(); }
        @Override public List<PostEntity> findByStatusAndPublishedAtAfter(PostStatus status, Instant publishedAfter) {
            return list.stream()
                    .filter(p -> p.getStatus() == status && p.getPublishedAt() != null && p.getPublishedAt().isAfter(publishedAfter))
                    .toList();
        }
        @Override public void deleteByVideoId(UUID videoId) {
            list.removeIf(p -> p.getVideoId().equals(videoId));
        }

        @Override public <S extends PostEntity> S save(S entity) { list.add(entity); return entity; }
        @Override public void flush() {}
        @Override public <S extends PostEntity> S saveAndFlush(S entity) { return save(entity); }
        @Override public <S extends PostEntity> List<S> saveAllAndFlush(Iterable<S> entities) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<PostEntity> entities) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> uuids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public PostEntity getOne(UUID id) { return null; }
        @Override @Deprecated @SuppressWarnings("deprecation") public PostEntity getById(UUID id) { return null; }
        @Override public PostEntity getReferenceById(UUID id) { return null; }
        @Override public <S extends PostEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends PostEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
        @Override public <S extends PostEntity> List<S> saveAll(Iterable<S> entities) { return List.of(); }
        @Override public List<PostEntity> findAll() { return list; }
        @Override public List<PostEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public Optional<PostEntity> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public long count() { return list.size(); }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(PostEntity entity) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends PostEntity> entities) {}
        @Override public void deleteAll() { list.clear(); }
        @Override public List<PostEntity> findAll(Sort sort) { return list; }
        @Override public Page<PostEntity> findAll(Pageable pageable) { return Page.empty(); }
        @Override public <S extends PostEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends PostEntity> Page<S> findAll(Example<S> example, Pageable pageable) { return Page.empty(); }
        @Override public <S extends PostEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends PostEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends PostEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { return null; }
    }

    private static class InMemoryStatRepo implements PostStatRepository {
        final List<PostStatEntity> list = new ArrayList<>();

        @Override
        public List<PostStatEntity> findByPostIdOrderByCollectedAtAsc(UUID postId) {
            return list.stream()
                    .filter(s -> s.getPostId().equals(postId))
                    .sorted(Comparator.comparing(PostStatEntity::getCollectedAt))
                    .toList();
        }

        @Override
        public List<PostStatEntity> findByPostIdInOrderByCollectedAtAsc(java.util.Collection<UUID> postIds) {
            return list.stream()
                    .filter(s -> postIds.contains(s.getPostId()))
                    .sorted(Comparator.comparing(PostStatEntity::getCollectedAt))
                    .toList();
        }

        @Override
        public void deleteByPostIdIn(java.util.Collection<UUID> postIds) {
            list.removeIf(s -> postIds.contains(s.getPostId()));
        }

        @Override public <S extends PostStatEntity> S save(S entity) { list.add(entity); return entity; }
        @Override public void flush() {}
        @Override public <S extends PostStatEntity> S saveAndFlush(S entity) { return save(entity); }
        @Override public <S extends PostStatEntity> List<S> saveAllAndFlush(Iterable<S> entities) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<PostStatEntity> entities) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> uuids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public PostStatEntity getOne(UUID id) { return null; }
        @Override @Deprecated @SuppressWarnings("deprecation") public PostStatEntity getById(UUID id) { return null; }
        @Override public PostStatEntity getReferenceById(UUID id) { return null; }
        @Override public <S extends PostStatEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends PostStatEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
        @Override public <S extends PostStatEntity> List<S> saveAll(Iterable<S> entities) {
            List<S> saved = new ArrayList<>();
            for (S e : entities) { list.add(e); saved.add(e); }
            return saved;
        }
        @Override public List<PostStatEntity> findAll() { return list; }
        @Override public List<PostStatEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public Optional<PostStatEntity> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public long count() { return list.size(); }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(PostStatEntity entity) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends PostStatEntity> entities) {}
        @Override public void deleteAll() { list.clear(); }
        @Override public List<PostStatEntity> findAll(Sort sort) { return list; }
        @Override public Page<PostStatEntity> findAll(Pageable pageable) { return Page.empty(); }
        @Override public <S extends PostStatEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends PostStatEntity> Page<S> findAll(Example<S> example, Pageable pageable) { return Page.empty(); }
        @Override public <S extends PostStatEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends PostStatEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends PostStatEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { return null; }
    }
}
