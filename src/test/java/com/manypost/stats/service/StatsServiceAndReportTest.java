package com.manypost.stats.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.common.domain.VideoStatus;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import com.manypost.settings.service.SettingsService;
import com.manypost.stats.collector.PlatformStatsCollector;
import com.manypost.stats.collector.PlatformStatsCollector.CollectedPostStats;
import com.manypost.stats.dto.PostStatsDetailResponse;
import com.manypost.stats.dto.StatsSummaryResponse;
import com.manypost.stats.entity.FollowerSnapshotEntity;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.entity.PostStatEntity;
import com.manypost.stats.repository.FollowerSnapshotRepository;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.stats.service.StatsService.CollectResult;
import com.manypost.stats.worker.DailyReportWorker;
import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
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
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;

class StatsServiceAndReportTest {

    @Test
    void collectSummaryAndDailyReport_aggregateMetricsAndSendOncePerDay() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T16:05:00Z"), ZoneId.of("Asia/Kolkata")); // 21:35 IST
        InMemoryPostRepo postRepo = new InMemoryPostRepo();
        InMemoryPostStatRepo statRepo = new InMemoryPostStatRepo();
        InMemorySnapshotRepo snapshotRepo = new InMemorySnapshotRepo();
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();

        UUID vidId = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(vidId);
        video.setProductName("Rayon Anarkali");
        video.setStatus(VideoStatus.POSTED);
        video.setCreatedAt(Instant.parse("2026-11-30T10:00:00Z"));
        videoRepo.save(video);

        UUID ytPostId = UUID.randomUUID();
        PostEntity ytPost = new PostEntity();
        ytPost.setId(ytPostId);
        ytPost.setVideoId(vidId);
        ytPost.setPlatform(Platform.YOUTUBE);
        ytPost.setTitle("Rayon Anarkali Shorts");
        ytPost.setPostUrl("https://youtube.com/shorts/yt1");
        ytPost.setStatus(PostStatus.PUBLISHED);
        ytPost.setPublishedAt(Instant.parse("2026-12-01T10:00:00Z"));
        postRepo.save(ytPost);

        // Yesterday snapshot so delta (+50) can be asserted
        FollowerSnapshotEntity yesterday = new FollowerSnapshotEntity();
        yesterday.setId(UUID.randomUUID());
        yesterday.setPlatform("YOUTUBE");
        yesterday.setSnapshotDate(LocalDate.of(2026, 11, 30));
        yesterday.setFollowers(400L);
        snapshotRepo.save(yesterday);

        PlatformStatsCollector ytCollector = new PlatformStatsCollector() {
            @Override public Platform platform() { return Platform.YOUTUBE; }
            @Override public CollectedPostStats fetchPostStats(PostEntity p) {
                return new CollectedPostStats(900L, 75L, 8L, 0L, 0L, 4);
            }
            @Override public Long fetchFollowerCount() { return 450L; }
        };

        StatsService statsService = new StatsService(
                postRepo, statRepo, snapshotRepo, videoRepo, List.of(ytCollector), clock);

        CollectResult result = statsService.collectRecentStats();
        assertEquals(1, result.postsUpdated());
        assertEquals(1, result.snapshotsUpdated());

        StatsSummaryResponse summary = statsService.getSummary(7);
        assertEquals(900L, summary.totalViews());
        assertEquals(75L, summary.totalLikes());
        assertEquals(8L, summary.totalComments());
        assertEquals(450L, summary.platforms().getFirst().followers());
        assertEquals(50L, summary.platforms().getFirst().followerDelta());
        assertEquals("Rayon Anarkali Shorts", summary.topPosts().getFirst().title());

        PostStatsDetailResponse detail = statsService.getPostStats(ytPostId);
        assertEquals(900L, detail.views());
        assertEquals(1, detail.history().size());

        SettingsEntity settings = new SettingsEntity();
        settings.setId(1);
        settings.setReportTime("21:30");
        SettingsService settingsService = new SettingsService(new InMemorySettingsRepo(settings), clock);
        DailyReportService reportService = new DailyReportService(statsService, settingsService, videoRepo, clock);

        List<String> sentMessages = new ArrayList<>();
        Notifier notifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "12345"; }
            @Override public void sendMessage(String chatId, String text) { sentMessages.add(text); }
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
        DailyReportWorker worker = new DailyReportWorker(
                settingsService, statsService, reportService, notifier, props, clock);

        worker.tick();
        worker.tick(); // same IST day should not send twice
        assertEquals(1, sentMessages.size());
        assertTrue(sentMessages.getFirst().contains("900 views"));
        assertTrue(sentMessages.getFirst().contains("+50"));
    }

    @Test
    void collectRecentStats_notifiesOnceWhenPostCrossesViewMilestone() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T16:05:00Z"), ZoneId.of("Asia/Kolkata"));
        InMemoryPostRepo postRepo = new InMemoryPostRepo();
        InMemoryPostStatRepo statRepo = new InMemoryPostStatRepo();
        InMemorySnapshotRepo snapshotRepo = new InMemorySnapshotRepo();
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();

        UUID vidId = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(vidId);
        video.setProductName("Silk Kurti");
        video.setStatus(VideoStatus.POSTED);
        video.setCreatedAt(Instant.parse("2026-11-30T10:00:00Z"));
        videoRepo.save(video);

        PostEntity ytPost = new PostEntity();
        ytPost.setId(UUID.randomUUID());
        ytPost.setVideoId(vidId);
        ytPost.setPlatform(Platform.YOUTUBE);
        ytPost.setTitle("Silk Kurti Shorts");
        ytPost.setPostUrl("https://youtube.com/shorts/yt100");
        ytPost.setStatus(PostStatus.PUBLISHED);
        ytPost.setPublishedAt(Instant.parse("2026-12-01T10:00:00Z"));
        postRepo.save(ytPost);

        long[] currentViews = {120L};
        PlatformStatsCollector ytCollector = new PlatformStatsCollector() {
            @Override public Platform platform() { return Platform.YOUTUBE; }
            @Override public CollectedPostStats fetchPostStats(PostEntity p) {
                return new CollectedPostStats(currentViews[0], 10L, 1L, 0L, 0L, 1);
            }
            @Override public Long fetchFollowerCount() { return null; }
        };

        List<String> alerts = new ArrayList<>();
        Notifier notifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "12345"; }
            @Override public void sendMessage(String chatId, String text) { alerts.add(text); }
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {}
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        });

        StatsService statsService = new StatsService(
                postRepo, statRepo, snapshotRepo, videoRepo, List.of(ytCollector), clock, notifier);

        statsService.collectRecentStats(); // 0 -> 120 crosses 100 milestone
        assertEquals(1, alerts.size());
        assertTrue(alerts.getFirst().contains("100+ views"));

        currentViews[0] = 180L;
        statsService.collectRecentStats(); // still below 500 -> should not spam
        assertEquals(1, alerts.size());
    }

    @Test
    void collectVideoStats_fetchesLiveMetricsForVideoOnDemand() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-02T15:30:00Z"), ZoneId.of("Asia/Kolkata"));
        InMemoryPostRepo postRepo = new InMemoryPostRepo();
        InMemoryPostStatRepo statRepo = new InMemoryPostStatRepo();
        InMemorySnapshotRepo snapshotRepo = new InMemorySnapshotRepo();
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();

        UUID vidId = UUID.randomUUID();
        PostEntity ytPost = new PostEntity();
        ytPost.setId(UUID.randomUUID());
        ytPost.setVideoId(vidId);
        ytPost.setPlatform(Platform.YOUTUBE);
        ytPost.setStatus(PostStatus.PUBLISHED);
        ytPost.setPublishedAt(Instant.parse("2026-12-02T15:00:00Z"));
        postRepo.save(ytPost);

        PlatformStatsCollector ytCollector = new PlatformStatsCollector() {
            @Override public Platform platform() { return Platform.YOUTUBE; }
            @Override public CollectedPostStats fetchPostStats(PostEntity p) {
                return new CollectedPostStats(42L, 7L, 2L, 0L, 0L, null);
            }
            @Override public Long fetchFollowerCount() { return null; }
        };

        StatsService statsService = new StatsService(
                postRepo, statRepo, snapshotRepo, videoRepo, List.of(ytCollector), clock);

        int firstUpdate = statsService.collectVideoStats(vidId);
        assertEquals(1, firstUpdate);
        assertEquals(42L, statsService.getPostStats(ytPost.getId()).views());

        // Immediate second call within 15s cooldown reuses snapshot without redundant API call
        int throttledUpdate = statsService.collectVideoStats(vidId);
        assertEquals(0, throttledUpdate);
    }

    private static class InMemoryPostRepo implements PostRepository {
        final Map<UUID, PostEntity> store = new HashMap<>();
        @Override public <S extends PostEntity> S save(S e) { store.put(e.getId(), e); return e; }
        @Override public Optional<PostEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
        @Override public List<PostEntity> findByVideoId(UUID vid) { return store.values().stream().filter(p -> p.getVideoId().equals(vid)).toList(); }
        @Override public Optional<PostEntity> findByVideoIdAndPlatform(UUID vid, Platform platform) { return Optional.empty(); }
        @Override public Page<PostEntity> findAllByOrderByPublishedAtDesc(Pageable p) { return Page.empty(); }
        @Override public List<PostEntity> findByStatusAndPublishedAtAfter(PostStatus s, Instant after) {
            return store.values().stream().filter(p -> p.getStatus() == s && p.getPublishedAt().isAfter(after)).toList();
        }
        @Override public void deleteByVideoId(UUID videoId) {
            store.values().removeIf(p -> p.getVideoId().equals(videoId));
        }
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
        @Override public List<PostStatEntity> findByPostIdInOrderByCollectedAtAsc(java.util.Collection<UUID> postIds) {
            return list.stream().filter(s -> postIds.contains(s.getPostId()))
                    .sorted(Comparator.comparing(PostStatEntity::getCollectedAt)).toList();
        }
        @Override public void deleteByPostIdIn(java.util.Collection<UUID> postIds) {
            list.removeIf(s -> postIds.contains(s.getPostId()));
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
        @Override public <S extends PostStatEntity> List<S> saveAll(Iterable<S> es) {
            List<S> saved = new ArrayList<>();
            for (S e : es) { list.add(e); saved.add(e); }
            return saved;
        }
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
        @Override public <S extends FollowerSnapshotEntity> S save(S e) {
            list.removeIf(s -> s.getId().equals(e.getId()));
            list.add(e);
            return e;
        }
        @Override public Optional<FollowerSnapshotEntity> findByPlatformAndSnapshotDate(String p, LocalDate d) {
            return list.stream().filter(s -> s.getPlatform().equals(p) && s.getSnapshotDate().equals(d)).findFirst();
        }
        @Override public Optional<FollowerSnapshotEntity> findFirstByPlatformAndSnapshotDateBeforeOrderBySnapshotDateDesc(String p, LocalDate d) {
            return list.stream().filter(s -> s.getPlatform().equals(p) && s.getSnapshotDate().isBefore(d))
                    .max(Comparator.comparing(FollowerSnapshotEntity::getSnapshotDate));
        }
        @Override public List<FollowerSnapshotEntity> findBySnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(LocalDate since) {
            return list.stream().filter(s -> !s.getSnapshotDate().isBefore(since))
                    .sorted(Comparator.comparing(FollowerSnapshotEntity::getSnapshotDate)).toList();
        }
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
        @Override public Optional<FollowerSnapshotEntity> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public List<FollowerSnapshotEntity> findAll() { return list; }
        @Override public List<FollowerSnapshotEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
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

    private static class InMemorySettingsRepo implements SettingsRepository {
        private final SettingsEntity entity;
        InMemorySettingsRepo(SettingsEntity entity) { this.entity = entity; }
        @Override public Optional<SettingsEntity> findById(Integer id) { return Optional.of(entity); }
        @Override public <S extends SettingsEntity> S save(S s) { return s; }
        @Override public void flush() {}
        @Override public <S extends SettingsEntity> S saveAndFlush(S s) { return s; }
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
        @Override public List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(VideoStatus s, Instant c) { return List.of(); }
        @Override public Page<VideoEntity> findByStatusOrderByCreatedAtDesc(VideoStatus s, Pageable p) { return Page.empty(); }
        @Override public Page<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s, Pageable p) { return Page.empty(); }
        @Override public List<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s) { return List.of(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s) { return Optional.empty(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus s) { return Optional.empty(); }
        @Override public long countByStatus(VideoStatus s) { return 0; }
        @Override public Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable p) { return Page.empty(); }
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
}
