package com.manypost.stats.service;

import com.manypost.common.domain.Platform;
import com.manypost.common.exception.NotFoundException;
import com.manypost.stats.dto.VideoAnalyticsResponse;
import com.manypost.stats.dto.VideoAnalyticsResponse.PlatformAnalytics;
import com.manypost.stats.dto.VideoAnalyticsResponse.StatPoint;
import com.manypost.stats.dto.VideoStatsOverview;
import com.manypost.stats.dto.VideoStatsOverview.PlatformQuickStat;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.entity.PostStatEntity;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VideoAnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(VideoAnalyticsService.class);

    private static final List<Platform> ORDERED_PLATFORMS = List.of(
            Platform.YOUTUBE,
            Platform.INSTAGRAM,
            Platform.FACEBOOK
    );

    private final VideoRepository videoRepository;
    private final PostRepository postRepository;
    private final PostStatRepository postStatRepository;
    private final StatsService statsService;

    public VideoAnalyticsService(
            VideoRepository videoRepository,
            PostRepository postRepository,
            PostStatRepository postStatRepository
    ) {
        this(videoRepository, postRepository, postStatRepository, null);
    }

    @Autowired
    public VideoAnalyticsService(
            VideoRepository videoRepository,
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            StatsService statsService
    ) {
        this.videoRepository = videoRepository;
        this.postRepository = postRepository;
        this.postStatRepository = postStatRepository;
        this.statsService = statsService;
    }

    @Transactional(readOnly = true)
    public VideoAnalyticsResponse getVideoAnalytics(UUID videoId) {
        return getVideoAnalytics(videoId, false);
    }

    public VideoAnalyticsResponse getVideoAnalytics(UUID videoId, boolean refreshLive) {
        if (refreshLive && statsService != null) {
            try {
                statsService.collectVideoStats(videoId);
            } catch (Exception ex) {
                log.warn("Live video stats collection skipped for {}: {}", videoId, ex.getMessage());
            }
        }
        return loadCachedVideoAnalytics(videoId);
    }

    @Transactional(readOnly = true)
    public VideoAnalyticsResponse loadCachedVideoAnalytics(UUID videoId) {
        VideoEntity video = videoRepository.findById(videoId)
                .orElseThrow(() -> new NotFoundException("Video not found: " + videoId));

        List<PostEntity> posts = postRepository.findByVideoId(videoId);
        Map<Platform, PostEntity> postsByPlatform = new EnumMap<>(Platform.class);
        List<UUID> postIds = new ArrayList<>();
        for (PostEntity post : posts) {
            postsByPlatform.put(post.getPlatform(), post);
            if (post.getId() != null) {
                postIds.add(post.getId());
            }
        }

        Map<UUID, List<PostStatEntity>> statsByPostId = new HashMap<>();
        if (!postIds.isEmpty()) {
            for (PostStatEntity stat : postStatRepository.findByPostIdInOrderByCollectedAtAsc(postIds)) {
                statsByPostId.computeIfAbsent(stat.getPostId(), ignored -> new ArrayList<>()).add(stat);
            }
        }

        List<PlatformAnalytics> platformList = new ArrayList<>();
        long totalViews = 0;
        long totalLikes = 0;
        long totalComments = 0;

        for (Platform platform : ORDERED_PLATFORMS) {
            PostEntity post = postsByPlatform.get(platform);
            List<PostStatEntity> postStats = post != null && post.getId() != null
                    ? statsByPostId.getOrDefault(post.getId(), List.of())
                    : List.of();
            PlatformAnalytics pa = buildPlatformAnalytics(platform, post, postStats);
            platformList.add(pa);
            totalViews += pa.views();
            totalLikes += pa.likes();
            totalComments += pa.comments();
        }

        return new VideoAnalyticsResponse(
                video.getId(),
                video.getProductName(),
                video.getStorageKey(),
                video.getPublicUrl(),
                video.getStatus(),
                totalViews,
                totalLikes,
                totalComments,
                platformList
        );
    }

    /** Returns individual totals and per-platform quick metrics for every video that has posts. */
    @Transactional(readOnly = true)
    public List<VideoStatsOverview> getAllVideosOverview() {
        List<PostEntity> allPosts = postRepository.findAll();
        if (allPosts.isEmpty()) {
            return List.of();
        }

        List<UUID> postIds = allPosts.stream().map(PostEntity::getId).filter(Objects::nonNull).toList();
        Map<UUID, PostStatEntity> latestByPostId = new HashMap<>();
        if (!postIds.isEmpty()) {
            for (PostStatEntity stat : postStatRepository.findByPostIdInOrderByCollectedAtAsc(postIds)) {
                latestByPostId.put(stat.getPostId(), stat);
            }
        }

        Map<UUID, Map<Platform, PostEntity>> postsByVideo = new HashMap<>();
        for (PostEntity post : allPosts) {
            if (post.getVideoId() != null && post.getPlatform() != null) {
                postsByVideo
                        .computeIfAbsent(post.getVideoId(), ignored -> new EnumMap<>(Platform.class))
                        .put(post.getPlatform(), post);
            }
        }

        List<VideoStatsOverview> result = new ArrayList<>();
        for (Map.Entry<UUID, Map<Platform, PostEntity>> entry : postsByVideo.entrySet()) {
            UUID vidId = entry.getKey();
            Map<Platform, PostEntity> byPlatform = entry.getValue();
            long totalViews = 0;
            long totalLikes = 0;
            long totalComments = 0;
            List<PlatformQuickStat> platformStats = new ArrayList<>();

            for (Platform platform : ORDERED_PLATFORMS) {
                PostEntity post = byPlatform.get(platform);
                if (post == null) {
                    platformStats.add(new PlatformQuickStat(platform, "NOT_POSTED", 0L, 0L, 0L));
                    continue;
                }
                PostStatEntity latest = latestByPostId.get(post.getId());
                long views = latest != null ? nonNull(latest.getViews()) : 0L;
                long likes = latest != null ? nonNull(latest.getLikes()) : 0L;
                long comments = latest != null ? nonNull(latest.getComments()) : 0L;
                totalViews += views;
                totalLikes += likes;
                totalComments += comments;
                platformStats.add(new PlatformQuickStat(platform, post.getStatus().name(), views, likes, comments));
            }

            result.add(new VideoStatsOverview(vidId, totalViews, totalLikes, totalComments, platformStats));
        }
        return result;
    }

    private PlatformAnalytics buildPlatformAnalytics(
            Platform platform,
            PostEntity post,
            List<PostStatEntity> stats) {
        if (post == null) {
            return new PlatformAnalytics(
                    platform, null, "NOT_POSTED", null, null, null,
                    0L, 0L, 0L, 0L, 0L, null, null, List.of()
            );
        }

        List<StatPoint> history = stats.stream()
                .map(s -> new StatPoint(
                        s.getCollectedAt(),
                        nonNull(s.getViews()),
                        nonNull(s.getLikes()),
                        nonNull(s.getComments())
                ))
                .toList();

        PostStatEntity latest = stats.isEmpty() ? null : stats.get(stats.size() - 1);
        return new PlatformAnalytics(
                platform,
                post.getId(),
                post.getStatus().name(),
                post.getPostUrl(),
                post.getPublishedAt(),
                post.getErrorMessage(),
                latest != null ? nonNull(latest.getViews()) : 0L,
                latest != null ? nonNull(latest.getLikes()) : 0L,
                latest != null ? nonNull(latest.getComments()) : 0L,
                latest != null ? nonNull(latest.getShares()) : 0L,
                latest != null ? nonNull(latest.getSaves()) : 0L,
                latest != null ? latest.getSubscribersGained() : null,
                latest != null ? latest.getCollectedAt() : null,
                history
        );
    }

    private long nonNull(Long value) {
        return value != null ? value : 0L;
    }
}
