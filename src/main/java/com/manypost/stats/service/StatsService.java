package com.manypost.stats.service;

import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.common.exception.NotFoundException;
import com.manypost.stats.collector.PlatformStatsCollector;
import com.manypost.stats.collector.PlatformStatsCollector.CollectedPostStats;
import com.manypost.stats.dto.PostStatsDetailResponse;
import com.manypost.stats.dto.StatsSummaryResponse;
import com.manypost.stats.dto.StatsSummaryResponse.FollowerTrendPoint;
import com.manypost.stats.dto.StatsSummaryResponse.PlatformSummary;
import com.manypost.stats.dto.StatsSummaryResponse.TopPostItem;
import com.manypost.stats.dto.VideoAnalyticsResponse.StatPoint;
import com.manypost.stats.entity.FollowerSnapshotEntity;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.entity.PostStatEntity;
import com.manypost.stats.repository.FollowerSnapshotRepository;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class StatsService {

    private static final Logger log = LoggerFactory.getLogger(StatsService.class);
    private static final List<Platform> ORDERED_PLATFORMS = List.of(
            Platform.YOUTUBE,
            Platform.INSTAGRAM,
            Platform.FACEBOOK
    );
    private static final List<Long> VIEW_MILESTONES = List.of(100L, 500L, 1_000L, 5_000L, 10_000L, 50_000L, 100_000L);

    private final PostRepository postRepository;
    private final PostStatRepository postStatRepository;
    private final FollowerSnapshotRepository followerSnapshotRepository;
    private final VideoRepository videoRepository;
    private final Map<Platform, PlatformStatsCollector> collectors;
    private final Clock clock;
    private final Notifier notifier;

    public StatsService(
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            FollowerSnapshotRepository followerSnapshotRepository,
            VideoRepository videoRepository,
            List<PlatformStatsCollector> collectorList,
            Clock clock
    ) {
        this(postRepository, postStatRepository, followerSnapshotRepository, videoRepository, collectorList, clock, null);
    }

    @Autowired
    public StatsService(
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            FollowerSnapshotRepository followerSnapshotRepository,
            VideoRepository videoRepository,
            List<PlatformStatsCollector> collectorList,
            Clock clock,
            Notifier notifier
    ) {
        this.postRepository = postRepository;
        this.postStatRepository = postStatRepository;
        this.followerSnapshotRepository = followerSnapshotRepository;
        this.videoRepository = videoRepository;
        this.collectors = new EnumMap<>(Platform.class);
        if (collectorList != null) {
            for (PlatformStatsCollector c : collectorList) {
                this.collectors.put(c.platform(), c);
            }
        }
        this.clock = clock;
        this.notifier = notifier;
    }

    public CollectResult collectRecentStats() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(30, ChronoUnit.DAYS);
        List<PostEntity> recentPosts = postRepository.findByStatusAndPublishedAtAfter(PostStatus.PUBLISHED, cutoff);

        Map<UUID, Long> maxViewsByPost = new java.util.HashMap<>();
        List<UUID> recentPostIds = recentPosts.stream().map(PostEntity::getId).filter(Objects::nonNull).toList();
        if (!recentPostIds.isEmpty()) {
            for (PostStatEntity existing : postStatRepository.findByPostIdInOrderByCollectedAtAsc(recentPostIds)) {
                if (existing.getViews() != null) {
                    maxViewsByPost.merge(existing.getPostId(), existing.getViews(), Math::max);
                }
            }
        }

        int postsUpdated = 0;
        for (PostEntity post : recentPosts) {
            PlatformStatsCollector collector = collectors.get(post.getPlatform());
            if (collector == null) {
                continue;
            }
            try {
                CollectedPostStats metrics = collector.fetchPostStats(post);
                long previousMaxViews = maxViewsByPost.getOrDefault(post.getId(), 0L);

                PostStatEntity stat = new PostStatEntity();
                stat.setId(UUID.randomUUID());
                stat.setPostId(post.getId());
                stat.setCollectedAt(now);
                stat.setViews(metrics.views());
                stat.setLikes(metrics.likes());
                stat.setComments(metrics.comments());
                stat.setShares(metrics.shares());
                stat.setSaves(metrics.saves());
                stat.setSubscribersGained(metrics.subscribersGained());
                postStatRepository.save(stat);
                postsUpdated++;

                notifyViewMilestoneIfCrossed(post, previousMaxViews, metrics.views());
            } catch (Exception ex) {
                log.warn("Stats collection failed for {} post {}: {}",
                        post.getPlatform(), post.getId(), ex.getMessage());
                if (notifier != null) {
                    notifier.sendThrottledAlert(
                            "post-stats:" + post.getPlatform().name(),
                            "Stats collection failed for " + post.getPlatform().name() + ": " + truncate(ex.getMessage(), 150),
                            Duration.ofHours(6)
                    );
                }
            }
        }

        LocalDate todayIst = LocalDate.now(clock);
        int snapshotsUpdated = 0;
        for (Platform platform : ORDERED_PLATFORMS) {
            PlatformStatsCollector collector = collectors.get(platform);
            if (collector == null) {
                continue;
            }
            try {
                Long followers = collector.fetchFollowerCount();
                if (followers != null) {
                    FollowerSnapshotEntity snapshot = followerSnapshotRepository
                            .findByPlatformAndSnapshotDate(platform.name(), todayIst)
                            .orElseGet(() -> {
                                FollowerSnapshotEntity created = new FollowerSnapshotEntity();
                                created.setId(UUID.randomUUID());
                                created.setPlatform(platform.name());
                                created.setSnapshotDate(todayIst);
                                return created;
                            });
                    snapshot.setFollowers(followers);
                    followerSnapshotRepository.save(snapshot);
                    snapshotsUpdated++;
                }
            } catch (Exception ex) {
                log.warn("Follower snapshot failed for {}: {}", platform, ex.getMessage());
                if (notifier != null) {
                    notifier.sendThrottledAlert(
                            "follower-stats:" + platform.name(),
                            "Follower sync failed for " + platform.name() + ": " + truncate(ex.getMessage(), 150),
                            Duration.ofHours(6)
                    );
                }
            }
        }
        return new CollectResult(postsUpdated, snapshotsUpdated);
    }

    public int collectVideoStats(UUID videoId) {
        if (videoId == null) {
            return 0;
        }
        Instant now = clock.instant();
        List<PostEntity> publishedPosts = postRepository.findByVideoId(videoId).stream()
                .filter(p -> p.getStatus() == PostStatus.PUBLISHED && collectors.containsKey(p.getPlatform()))
                .toList();
        if (publishedPosts.isEmpty()) {
            return 0;
        }

        List<UUID> postIds = publishedPosts.stream().map(PostEntity::getId).filter(Objects::nonNull).toList();
        Map<UUID, List<PostStatEntity>> existingByPost = new java.util.HashMap<>();
        if (!postIds.isEmpty()) {
            for (PostStatEntity stat : postStatRepository.findByPostIdInOrderByCollectedAtAsc(postIds)) {
                existingByPost.computeIfAbsent(stat.getPostId(), ignored -> new ArrayList<>()).add(stat);
            }
        }

        record PendingFetch(
                PostEntity post,
                long previousMaxViews,
                CompletableFuture<CollectedPostStats> future
        ) {}

        List<PendingFetch> pending = new ArrayList<>();
        for (PostEntity post : publishedPosts) {
            List<PostStatEntity> existingStats = existingByPost.getOrDefault(post.getId(), List.of());
            if (!existingStats.isEmpty()) {
                Instant lastCollected = existingStats.getLast().getCollectedAt();
                if (lastCollected != null && Duration.between(lastCollected, now).toSeconds() < 15) {
                    continue;
                }
            }
            long previousMaxViews = existingStats.stream()
                    .map(PostStatEntity::getViews)
                    .filter(Objects::nonNull)
                    .max(Long::compareTo)
                    .orElse(0L);
            PlatformStatsCollector collector = collectors.get(post.getPlatform());
            CompletableFuture<CollectedPostStats> future = CompletableFuture
                    .supplyAsync(() -> collector.fetchPostStats(post))
                    .orTimeout(6, TimeUnit.SECONDS);
            pending.add(new PendingFetch(post, previousMaxViews, future));
        }

        if (pending.isEmpty()) {
            return 0;
        }

        List<PostStatEntity> toSave = new ArrayList<>();
        List<PendingFetch> succeeded = new ArrayList<>();
        for (PendingFetch item : pending) {
            try {
                CollectedPostStats metrics = item.future().join();
                PostStatEntity stat = new PostStatEntity();
                stat.setId(UUID.randomUUID());
                stat.setPostId(item.post().getId());
                stat.setCollectedAt(now);
                stat.setViews(metrics.views());
                stat.setLikes(metrics.likes());
                stat.setComments(metrics.comments());
                stat.setShares(metrics.shares());
                stat.setSaves(metrics.saves());
                stat.setSubscribersGained(metrics.subscribersGained());
                toSave.add(stat);
                succeeded.add(item);
            } catch (Exception ex) {
                log.warn("Live stats fetch failed for {} post {}: {}",
                        item.post().getPlatform(), item.post().getId(), ex.getMessage());
            }
        }

        if (toSave.isEmpty()) {
            return 0;
        }
        postStatRepository.saveAll(toSave);
        for (int i = 0; i < succeeded.size(); i++) {
            notifyViewMilestoneIfCrossed(succeeded.get(i).post(), succeeded.get(i).previousMaxViews(), toSave.get(i).getViews());
        }
        return toSave.size();
    }

    private void notifyViewMilestoneIfCrossed(PostEntity post, long previousMaxViews, Long rawNewViews) {
        if (notifier == null || rawNewViews == null || rawNewViews <= 0) {
            return;
        }
        long newViews = rawNewViews;
        Long crossedMilestone = null;
        for (Long milestone : VIEW_MILESTONES) {
            if (previousMaxViews < milestone && newViews >= milestone) {
                crossedMilestone = milestone;
            }
        }
        if (crossedMilestone != null) {
            String urlPart = StringUtils.hasText(post.getPostUrl()) ? " (" + post.getPostUrl() + ")" : "";
            notifier.sendAlert("Milestone: \"" + resolvePostTitle(post) + "\" got "
                    + crossedMilestone + "+ views on " + post.getPlatform().name()
                    + " (current: " + newViews + " views)" + urlPart);
        }
    }

    private String truncate(String msg, int maxLen) {
        if (!StringUtils.hasText(msg)) {
            return "Unknown error";
        }
        String trimmed = msg.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen) + "...";
    }

    @Transactional(readOnly = true)
    public StatsSummaryResponse getSummary(int days) {
        int clampedDays = Math.min(90, Math.max(1, days));
        Instant cutoff = clock.instant().minus(clampedDays, ChronoUnit.DAYS);
        List<PostEntity> posts = postRepository.findByStatusAndPublishedAtAfter(PostStatus.PUBLISHED, cutoff);

        Map<Platform, List<PostEntity>> byPlatform = new EnumMap<>(Platform.class);
        for (Platform p : ORDERED_PLATFORMS) {
            byPlatform.put(p, new ArrayList<>());
        }
        for (PostEntity post : posts) {
            byPlatform.computeIfAbsent(post.getPlatform(), k -> new ArrayList<>()).add(post);
        }

        List<UUID> postIds = posts.stream().map(PostEntity::getId).filter(Objects::nonNull).toList();
        Map<UUID, PostStatEntity> latestByPost = new java.util.HashMap<>();
        if (!postIds.isEmpty()) {
            for (PostStatEntity stat : postStatRepository.findByPostIdInOrderByCollectedAtAsc(postIds)) {
                latestByPost.put(stat.getPostId(), stat);
            }
        }

        LocalDate todayIst = LocalDate.now(clock);
        List<PlatformSummary> platformSummaries = new ArrayList<>();
        List<TopPostItem> allTopCandidates = new ArrayList<>();

        long totalViews = 0;
        long totalLikes = 0;
        long totalComments = 0;

        for (Platform platform : ORDERED_PLATFORMS) {
            List<PostEntity> pPosts = byPlatform.getOrDefault(platform, List.of());
            long views = 0;
            long likes = 0;
            long comments = 0;

            for (PostEntity post : pPosts) {
                PostStatEntity latest = latestByPost.get(post.getId());
                long v = latest != null && latest.getViews() != null ? latest.getViews() : 0L;
                long l = latest != null && latest.getLikes() != null ? latest.getLikes() : 0L;
                long c = latest != null && latest.getComments() != null ? latest.getComments() : 0L;
                views += v;
                likes += l;
                comments += c;

                allTopCandidates.add(new TopPostItem(
                        post.getId(),
                        post.getVideoId(),
                        resolvePostTitle(post),
                        post.getPlatform(),
                        post.getPostUrl(),
                        v,
                        l,
                        c,
                        post.getPublishedAt()
                ));
            }

            Optional<FollowerSnapshotEntity> currentSnap = followerSnapshotRepository
                    .findByPlatformAndSnapshotDate(platform.name(), todayIst);
            if (currentSnap.isEmpty()) {
                currentSnap = followerSnapshotRepository
                        .findFirstByPlatformAndSnapshotDateBeforeOrderBySnapshotDateDesc(platform.name(), todayIst.plusDays(1));
            }
            Long followers = currentSnap.map(FollowerSnapshotEntity::getFollowers).orElse(null);
            Long delta = null;
            if (currentSnap.isPresent()) {
                Optional<FollowerSnapshotEntity> prevSnap = followerSnapshotRepository
                        .findFirstByPlatformAndSnapshotDateBeforeOrderBySnapshotDateDesc(
                                platform.name(), currentSnap.get().getSnapshotDate());
                if (prevSnap.isPresent()) {
                    delta = currentSnap.get().getFollowers() - prevSnap.get().getFollowers();
                }
            }

            platformSummaries.add(new PlatformSummary(
                    platform, pPosts.size(), views, likes, comments, followers, delta));
            totalViews += views;
            totalLikes += likes;
            totalComments += comments;
        }

        List<TopPostItem> topPosts = allTopCandidates.stream()
                .sorted(Comparator.comparingLong(TopPostItem::views).reversed())
                .limit(5)
                .toList();

        LocalDate sinceDate = todayIst.minusDays(clampedDays - 1L);
        List<FollowerTrendPoint> trend = followerSnapshotRepository
                .findBySnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(sinceDate)
                .stream()
                .map(s -> new FollowerTrendPoint(s.getSnapshotDate(), Platform.valueOf(s.getPlatform()), s.getFollowers()))
                .toList();

        return new StatsSummaryResponse(
                clampedDays,
                totalViews,
                totalLikes,
                totalComments,
                posts.size(),
                platformSummaries,
                topPosts,
                trend
        );
    }

    @Transactional(readOnly = true)
    public PostStatsDetailResponse getPostStats(UUID postId) {
        PostEntity post = postRepository.findById(postId)
                .orElseThrow(() -> new NotFoundException("Post not found: " + postId));
        List<PostStatEntity> stats = postStatRepository.findByPostIdOrderByCollectedAtAsc(postId);
        PostStatEntity latest = stats.isEmpty() ? null : stats.getLast();

        List<StatPoint> history = stats.stream()
                .map(s -> new StatPoint(
                        s.getCollectedAt(),
                        nonNull(s.getViews()),
                        nonNull(s.getLikes()),
                        nonNull(s.getComments())
                ))
                .toList();

        return new PostStatsDetailResponse(
                post.getId(),
                post.getVideoId(),
                post.getPlatform(),
                resolvePostTitle(post),
                post.getPostUrl(),
                post.getStatus(),
                post.getPublishedAt(),
                latest != null ? nonNull(latest.getViews()) : 0L,
                latest != null ? nonNull(latest.getLikes()) : 0L,
                latest != null ? nonNull(latest.getComments()) : 0L,
                latest != null ? nonNull(latest.getShares()) : 0L,
                latest != null ? nonNull(latest.getSaves()) : 0L,
                history
        );
    }

    private PostStatEntity latestStat(UUID postId) {
        List<PostStatEntity> stats = postStatRepository.findByPostIdOrderByCollectedAtAsc(postId);
        return stats.isEmpty() ? null : stats.getLast();
    }

    private String resolvePostTitle(PostEntity post) {
        if (StringUtils.hasText(post.getTitle())) {
            return post.getTitle();
        }
        Optional<VideoEntity> video = videoRepository.findById(post.getVideoId());
        if (video.isPresent() && StringUtils.hasText(video.get().getProductName())) {
            return video.get().getProductName();
        }
        return post.getPlatform().name() + " post";
    }

    private long nonNull(Long v) {
        return v != null ? v : 0L;
    }

    public record CollectResult(int postsUpdated, int snapshotsUpdated) {}
}
