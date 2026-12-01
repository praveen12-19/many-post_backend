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
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private final PostRepository postRepository;
    private final PostStatRepository postStatRepository;
    private final FollowerSnapshotRepository followerSnapshotRepository;
    private final VideoRepository videoRepository;
    private final Map<Platform, PlatformStatsCollector> collectors;
    private final Clock clock;

    public StatsService(
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            FollowerSnapshotRepository followerSnapshotRepository,
            VideoRepository videoRepository,
            List<PlatformStatsCollector> collectorList,
            Clock clock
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
    }

    public CollectResult collectRecentStats() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(30, ChronoUnit.DAYS);
        List<PostEntity> recentPosts = postRepository.findByStatusAndPublishedAtAfter(PostStatus.PUBLISHED, cutoff);

        int postsUpdated = 0;
        for (PostEntity post : recentPosts) {
            PlatformStatsCollector collector = collectors.get(post.getPlatform());
            if (collector == null) {
                continue;
            }
            try {
                CollectedPostStats metrics = collector.fetchPostStats(post);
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
            } catch (Exception ex) {
                log.warn("Stats collection failed for {} post {}: {}",
                        post.getPlatform(), post.getId(), ex.getMessage());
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
            }
        }
        return new CollectResult(postsUpdated, snapshotsUpdated);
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
                PostStatEntity latest = latestStat(post.getId());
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
