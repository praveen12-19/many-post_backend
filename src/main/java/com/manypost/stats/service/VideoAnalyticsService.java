package com.manypost.stats.service;

import com.manypost.common.domain.Platform;
import com.manypost.common.exception.NotFoundException;
import com.manypost.stats.dto.VideoAnalyticsResponse;
import com.manypost.stats.dto.VideoAnalyticsResponse.PlatformAnalytics;
import com.manypost.stats.dto.VideoAnalyticsResponse.StatPoint;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.entity.PostStatEntity;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VideoAnalyticsService {

    private static final List<Platform> ORDERED_PLATFORMS = List.of(
            Platform.YOUTUBE,
            Platform.INSTAGRAM,
            Platform.FACEBOOK
    );

    private final VideoRepository videoRepository;
    private final PostRepository postRepository;
    private final PostStatRepository postStatRepository;

    public VideoAnalyticsService(
            VideoRepository videoRepository,
            PostRepository postRepository,
            PostStatRepository postStatRepository
    ) {
        this.videoRepository = videoRepository;
        this.postRepository = postRepository;
        this.postStatRepository = postStatRepository;
    }

    @Transactional(readOnly = true)
    public VideoAnalyticsResponse getVideoAnalytics(UUID videoId) {
        VideoEntity video = videoRepository.findById(videoId)
                .orElseThrow(() -> new NotFoundException("Video not found: " + videoId));

        Map<Platform, PostEntity> postsByPlatform = new EnumMap<>(Platform.class);
        for (PostEntity post : postRepository.findByVideoId(videoId)) {
            postsByPlatform.put(post.getPlatform(), post);
        }

        List<PlatformAnalytics> platformList = new ArrayList<>();
        long totalViews = 0;
        long totalLikes = 0;
        long totalComments = 0;

        for (Platform platform : ORDERED_PLATFORMS) {
            PlatformAnalytics pa = buildPlatformAnalytics(platform, postsByPlatform.get(platform));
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

    private PlatformAnalytics buildPlatformAnalytics(Platform platform, PostEntity post) {
        if (post == null) {
            return new PlatformAnalytics(
                    platform, null, "NOT_POSTED", null, null, null,
                    0L, 0L, 0L, 0L, 0L, null, null, List.of()
            );
        }

        List<PostStatEntity> stats = postStatRepository.findByPostIdOrderByCollectedAtAsc(post.getId());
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
