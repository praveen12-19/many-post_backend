package com.manypost.stats.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.AiClient;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.common.domain.VideoStatus;
import com.manypost.stats.collector.PlatformStatsCollector;
import com.manypost.stats.collector.PlatformStatsCollector.CollectedPostStats;
import com.manypost.stats.entity.FollowerSnapshotEntity;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.entity.PostStatEntity;
import com.manypost.stats.repository.FollowerSnapshotRepository;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.stats.worker.MorningInsightsWorker;
import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;

class LowViewInsightsServiceTest {

    @Test
    void collectsFreshStatsAndDiagnosesAllThreePlatformsWithAiFixes() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-02T04:35:00Z"), ZoneId.of("Asia/Kolkata")); // 10:05 IST
        InMemoryPostRepo postRepo = new InMemoryPostRepo();
        InMemoryPostStatRepo statRepo = new InMemoryPostStatRepo();
        InMemorySnapshotRepo snapshotRepo = new InMemorySnapshotRepo();
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();

        UUID vidId = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(vidId);
        video.setProductName("Cotton Printed Kurti");
        video.setDurationSec(BigDecimal.valueOf(42.0));
        video.setStatus(VideoStatus.POSTED);
        video.setCreatedAt(Instant.parse("2026-11-30T10:00:00Z"));
        videoRepo.save(video);

        Instant twoDaysAgo = Instant.parse("2026-11-30T12:30:00Z"); // 18:00 IST

        PostEntity ytPost = post(vidId, Platform.YOUTUBE, PostStatus.PUBLISHED, twoDaysAgo,
                "Cotton Printed Kurti Long Title", "No hashtags here");
        PostEntity igPost = post(vidId, Platform.INSTAGRAM, PostStatus.PUBLISHED, twoDaysAgo,
                null, "Pretty dress #kurti #fashion #ootd #meesho #style");
        PostEntity fbPost = post(vidId, Platform.FACEBOOK, PostStatus.FAILED, null,
                null, "FB post caption #dress");
        fbPost.setErrorMessage("Page token expired");
        postRepo.save(ytPost);
        postRepo.save(igPost);
        postRepo.save(fbPost);

        List<PlatformStatsCollector> collectors = List.of(
                stubCollector(Platform.YOUTUBE, 45L, 0L, 0L),
                stubCollector(Platform.INSTAGRAM, 110L, 8L, 2L)
        );

        StatsService statsService = new StatsService(postRepo, statRepo, snapshotRepo, videoRepo, collectors, clock);
        PromptTemplateLoader loader = new PromptTemplateLoader();
        loader.loadAll();
        AiClient aiClient = (prompt, imgs) -> """
                {
                  "youtubeAction": "Add #Shorts to YouTube titles under 60 chars and trim cuts under 25s.",
                  "instagramAction": "Engagement rate is healthy (9%); use a stronger first-2s movement hook.",
                  "facebookAction": "Reconnect the Facebook Page token immediately so FB Reels publish cleanly.",
                  "productionFixes": [
                    "Keep uploaded videos under 25 seconds for higher retention.",
                    "Open every video with a clear visual outfit hook in the first 2 seconds.",
                    "Refresh Meta Page token in Settings so Facebook stops failing."
                  ]
                }
                """;

        LowViewInsightsService service = new LowViewInsightsService(
                statsService, postRepo, statRepo, videoRepo, aiClient, loader, new ObjectMapper(), clock
        );

        String report = service.collectAndBuildMorningReport();

        assertTrue(report.contains("10 AM Low-View Insights"));
        assertTrue(report.contains("YouTube Shorts"));
        assertTrue(report.contains("Instagram Reels"));
        assertTrue(report.contains("Facebook Reels"));
        assertTrue(report.contains("45 views"));
        assertTrue(report.contains("110 views"));
        assertTrue(report.contains("Title missing #Shorts tag"));
        assertTrue(report.contains("High engagement"));
        assertTrue(report.contains("Page token expired"));
        assertTrue(report.contains("Production Updates to Consider"));
        assertTrue(report.contains("Keep uploaded videos under 25 seconds"));
    }

    @Test
    void morningWorkerRunsOnlyAtFixed10AmIstAndOncePerDay() {
        InMemoryPostRepo postRepo = new InMemoryPostRepo();
        InMemoryPostStatRepo statRepo = new InMemoryPostStatRepo();
        InMemorySnapshotRepo snapshotRepo = new InMemorySnapshotRepo();
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();

        StatsService statsService = new StatsService(postRepo, statRepo, snapshotRepo, videoRepo, List.of(), Clock.systemUTC());
        List<String> sent = new ArrayList<>();
        Notifier notifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "999"; }
            @Override public void sendMessage(String chatId, String text) { sent.add(text); }
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {}
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        });

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null, null,
                null, null, new AppProperties.Scheduler(true)
        );

        // 09:45 IST -> must NOT send yet
        Clock before10Am = Clock.fixed(Instant.parse("2026-12-02T04:15:00Z"), ZoneId.of("Asia/Kolkata"));
        LowViewInsightsService earlyInsights = new LowViewInsightsService(
                statsService, postRepo, statRepo, videoRepo, null, null, new ObjectMapper(), before10Am
        );
        MorningInsightsWorker earlyWorker = new MorningInsightsWorker(earlyInsights, notifier, props, before10Am);
        earlyWorker.tick();
        assertTrue(sent.isEmpty());

        // 10:02 IST -> sends once even if ticked repeatedly
        Clock at10Am = Clock.fixed(Instant.parse("2026-12-02T04:32:00Z"), ZoneId.of("Asia/Kolkata"));
        AtomicInteger calls = new AtomicInteger();
        LowViewInsightsService insightsAt10 = new LowViewInsightsService(
                statsService, postRepo, statRepo, videoRepo, null, null, new ObjectMapper(), at10Am
        ) {
            @Override
            public String collectAndBuildMorningReport() {
                calls.incrementAndGet();
                return super.collectAndBuildMorningReport();
            }
        };
        MorningInsightsWorker worker = new MorningInsightsWorker(insightsAt10, notifier, props, at10Am);
        worker.tick();
        worker.tick();

        assertEquals(1, calls.get());
        assertEquals(1, sent.size());
        assertTrue(sent.getFirst().contains("YouTube Shorts"));
        assertTrue(sent.getFirst().contains("Instagram Reels"));
        assertTrue(sent.getFirst().contains("Facebook Reels"));
        assertFalse(sent.getFirst().isBlank());
    }

    private static PostEntity post(
            UUID videoId,
            Platform platform,
            PostStatus status,
            Instant publishedAt,
            String title,
            String caption
    ) {
        PostEntity p = new PostEntity();
        p.setId(UUID.randomUUID());
        p.setVideoId(videoId);
        p.setPlatform(platform);
        p.setStatus(status);
        p.setPublishedAt(publishedAt);
        p.setTitle(title);
        p.setCaption(caption);
        return p;
    }

    private static PlatformStatsCollector stubCollector(Platform platform, long views, long likes, long comments) {
        return new PlatformStatsCollector() {
            @Override public Platform platform() { return platform; }
            @Override public CollectedPostStats fetchPostStats(PostEntity p) {
                return new CollectedPostStats(views, likes, comments, 0L, 0L, null);
            }
            @Override public Long fetchFollowerCount() { return null; }
        };
    }

    private static class InMemoryVideoRepo implements VideoRepository {
        final Map<UUID, VideoEntity> store = new HashMap<>();
        @Override public <S extends VideoEntity> S save(S e) { store.put(e.getId(), e); return e; }
        @Override public Optional<VideoEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
        @Override public List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(VideoStatus s, Instant c) { return List.of(); }
        @Override public Page<VideoEntity> findByStatusOrderByCreatedAtDesc(VideoStatus s, Pageable p) { return Page.empty(); }
        @Override public Page<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s, Pageable p) { return Page.empty(); }
        @Override public List<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s) { return List.of(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s) { return Optional.empty(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus s) { return Optional.empty(); }
        @Override public long countByStatus(VideoStatus s) { return 0; }
        @Override public Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable p) { return Page.empty(); }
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
        @Override public void deleteById(UUID id) {}
        @Override public void delete(VideoEntity e) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends VideoEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<VideoEntity> findAll(Sort s) { return findAll(); }
        @Override public Page<VideoEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends VideoEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends VideoEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends VideoEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }

    private static class InMemoryPostRepo implements PostRepository {
        final Map<UUID, PostEntity> store = new HashMap<>();
        @Override public <S extends PostEntity> S save(S e) { store.put(e.getId(), e); return e; }
        @Override public List<PostEntity> findByVideoId(UUID videoId) {
            return store.values().stream().filter(p -> p.getVideoId().equals(videoId)).toList();
        }
        @Override public Optional<PostEntity> findByVideoIdAndPlatform(UUID v, Platform p) { return Optional.empty(); }
        @Override public Page<PostEntity> findAllByOrderByPublishedAtDesc(Pageable p) { return Page.empty(); }
        @Override public List<PostEntity> findByStatusAndPublishedAtAfter(PostStatus s, Instant after) {
            return store.values().stream()
                    .filter(p -> p.getStatus() == s && p.getPublishedAt() != null && p.getPublishedAt().isAfter(after))
                    .toList();
        }
        @Override public void deleteByVideoId(UUID videoId) {}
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
        @Override public Optional<PostEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
        @Override public boolean existsById(UUID id) { return store.containsKey(id); }
        @Override public long count() { return store.size(); }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(PostEntity e) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends PostEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<PostEntity> findAll(Sort s) { return findAll(); }
        @Override public Page<PostEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends PostEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends PostEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends PostEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends PostEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends PostEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }

    private static class InMemoryPostStatRepo implements PostStatRepository {
        final List<PostStatEntity> list = new ArrayList<>();
        @Override public <S extends PostStatEntity> S save(S e) { list.add(e); return e; }
        @Override public List<PostStatEntity> findByPostIdOrderByCollectedAtAsc(UUID postId) {
            return list.stream().filter(s -> s.getPostId().equals(postId))
                    .sorted(Comparator.comparing(PostStatEntity::getCollectedAt)).toList();
        }
        @Override public List<PostStatEntity> findByPostIdInOrderByCollectedAtAsc(Collection<UUID> postIds) {
            return list.stream().filter(s -> postIds.contains(s.getPostId()))
                    .sorted(Comparator.comparing(PostStatEntity::getCollectedAt)).toList();
        }
        @Override public void deleteByPostIdIn(Collection<UUID> postIds) {}
        @Override public <S extends PostStatEntity> List<S> saveAll(Iterable<S> es) {
            List<S> out = new ArrayList<>();
            for (S e : es) { list.add(e); out.add(e); }
            return out;
        }
        @Override public void flush() {}
        @Override public <S extends PostStatEntity> S saveAndFlush(S e) { return save(e); }
        @Override public <S extends PostStatEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<PostStatEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public PostStatEntity getOne(UUID id) { return null; }
        @Override @Deprecated @SuppressWarnings("deprecation") public PostStatEntity getById(UUID id) { return null; }
        @Override public PostStatEntity getReferenceById(UUID id) { return null; }
        @Override public <S extends PostStatEntity> List<S> findAll(Example<S> ex) { return List.of(); }
        @Override public <S extends PostStatEntity> List<S> findAll(Example<S> ex, Sort s) { return List.of(); }
        @Override public Optional<PostStatEntity> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public List<PostStatEntity> findAll() { return list; }
        @Override public List<PostStatEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public long count() { return list.size(); }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(PostStatEntity e) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends PostStatEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<PostStatEntity> findAll(Sort s) { return list; }
        @Override public Page<PostStatEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends PostStatEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends PostStatEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends PostStatEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends PostStatEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends PostStatEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }

    private static class InMemorySnapshotRepo implements FollowerSnapshotRepository {
        final List<FollowerSnapshotEntity> list = new ArrayList<>();
        @Override public <S extends FollowerSnapshotEntity> S save(S e) { list.add(e); return e; }
        @Override public Optional<FollowerSnapshotEntity> findByPlatformAndSnapshotDate(String p, LocalDate d) { return Optional.empty(); }
        @Override public Optional<FollowerSnapshotEntity> findFirstByPlatformAndSnapshotDateBeforeOrderBySnapshotDateDesc(String p, LocalDate d) { return Optional.empty(); }
        @Override public List<FollowerSnapshotEntity> findBySnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(LocalDate s) { return List.of(); }
        @Override public void flush() {}
        @Override public <S extends FollowerSnapshotEntity> S saveAndFlush(S e) { return save(e); }
        @Override public <S extends FollowerSnapshotEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<FollowerSnapshotEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public FollowerSnapshotEntity getOne(UUID id) { return null; }
        @Override @Deprecated @SuppressWarnings("deprecation") public FollowerSnapshotEntity getById(UUID id) { return null; }
        @Override public FollowerSnapshotEntity getReferenceById(UUID id) { return null; }
        @Override public <S extends FollowerSnapshotEntity> List<S> findAll(Example<S> ex) { return List.of(); }
        @Override public <S extends FollowerSnapshotEntity> List<S> findAll(Example<S> ex, Sort s) { return List.of(); }
        @Override public <S extends FollowerSnapshotEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public List<FollowerSnapshotEntity> findAll() { return list; }
        @Override public List<FollowerSnapshotEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public Optional<FollowerSnapshotEntity> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public long count() { return list.size(); }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(FollowerSnapshotEntity e) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends FollowerSnapshotEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<FollowerSnapshotEntity> findAll(Sort s) { return list; }
        @Override public Page<FollowerSnapshotEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends FollowerSnapshotEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends FollowerSnapshotEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends FollowerSnapshotEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends FollowerSnapshotEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends FollowerSnapshotEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }
}
