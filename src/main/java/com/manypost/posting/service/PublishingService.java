package com.manypost.posting.service;

import com.manypost.caption.CaptionService;
import com.manypost.caption.GeneratedCaption;
import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.common.domain.VideoStatus;
import com.manypost.common.dto.PageResponse;
import com.manypost.common.exception.NotFoundException;
import com.manypost.common.exception.ValidationException;
import com.manypost.posting.dto.PostResponse;
import com.manypost.posting.dto.RunNowResponse;
import com.manypost.posting.port.WebsiteSyncHook;
import com.manypost.posting.publisher.PlatformPublisher;
import com.manypost.posting.publisher.PublishResult;
import com.manypost.scheduler.entity.PostRunEntity;
import com.manypost.scheduler.repository.PostRunRepository;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.repository.PostRepository;
import com.manypost.telegram.port.PostingTrigger;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Primary
@Service
public class PublishingService implements PostingTrigger {

    private static final Logger log = LoggerFactory.getLogger(PublishingService.class);
    private static final int MAX_PLATFORM_ATTEMPTS = 3;
    private static final DateTimeFormatter MANUAL_SLOT_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final VideoRepository videoRepository;
    private final PostRepository postRepository;
    private final PostRunRepository postRunRepository;
    private final SettingsService settingsService;
    private final CaptionService captionService;
    private final Notifier notifier;
    private final WebsiteSyncHook websiteSyncHook;
    private final Map<Platform, PlatformPublisher> publishers;
    private final Clock clock;

    public PublishingService(
            VideoRepository videoRepository,
            PostRepository postRepository,
            PostRunRepository postRunRepository,
            SettingsService settingsService,
            CaptionService captionService,
            Notifier notifier,
            WebsiteSyncHook websiteSyncHook,
            List<PlatformPublisher> publisherList,
            Clock clock
    ) {
        this.videoRepository = videoRepository;
        this.postRepository = postRepository;
        this.postRunRepository = postRunRepository;
        this.settingsService = settingsService;
        this.captionService = captionService;
        this.notifier = notifier;
        this.websiteSyncHook = websiteSyncHook;
        this.publishers = new EnumMap<>(Platform.class);
        if (publisherList != null) {
            for (PlatformPublisher pub : publisherList) {
                this.publishers.put(pub.platform(), pub);
            }
        }
        this.clock = clock;
    }

    @Override
    public String triggerPostNow() {
        RunNowResponse resp = publishNow();
        return resp.message();
    }

    public RunNowResponse publishNow() {
        LocalDate todayIst = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        String manualSlot = "manual-" + nowIst.format(MANUAL_SLOT_FMT) + "-" + UUID.randomUUID().toString().substring(0, 6);

        Optional<VideoEntity> nextOpt = videoRepository.findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        if (nextOpt.isEmpty()) {
            return new RunNowResponse(null, null, "Approved queue is empty.", List.of());
        }

        PostRunEntity run = new PostRunEntity();
        run.setId(UUID.randomUUID());
        run.setRunDate(todayIst);
        run.setSlot(manualSlot);
        run.setVideoId(nextOpt.get().getId());
        run.setStatus("RUNNING");
        run.setCreatedAt(clock.instant());
        postRunRepository.save(run);

        return executePublish(nextOpt.get(), settingsService.getEntity(), run);
    }

    public RunNowResponse publishSlot(LocalDate runDate, String slot) {
        if (postRunRepository.existsByRunDateAndSlot(runDate, slot)) {
            return null;
        }

        PostRunEntity run = new PostRunEntity();
        run.setId(UUID.randomUUID());
        run.setRunDate(runDate);
        run.setSlot(slot);
        run.setStatus("RUNNING");
        run.setCreatedAt(clock.instant());
        try {
            run = postRunRepository.save(run);
        } catch (DataIntegrityViolationException ex) {
            return null;
        }

        Optional<VideoEntity> nextOpt = videoRepository.findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        if (nextOpt.isEmpty()) {
            run.setStatus("EMPTY");
            postRunRepository.save(run);
            notifier.sendAlert("Scheduled slot " + slot + " IST skipped: Approved queue is empty.");
            return new RunNowResponse(null, null, "Scheduled slot skipped: Approved queue is empty.", List.of());
        }

        run.setVideoId(nextOpt.get().getId());
        run = postRunRepository.save(run);
        return executePublish(nextOpt.get(), settingsService.getEntity(), run);
    }

    public PostResponse retryPost(UUID postId) {
        PostEntity post = postRepository.findById(postId)
                .orElseThrow(() -> new NotFoundException("Post not found: " + postId));
        if (post.getStatus() != PostStatus.FAILED) {
            throw new ValidationException("Only FAILED posts can be retried");
        }
        VideoEntity video = videoRepository.findById(post.getVideoId())
                .orElseThrow(() -> new NotFoundException("Video not found: " + post.getVideoId()));

        SettingsEntity settings = settingsService.getEntity();
        websiteSyncHook.syncBeforePublish(video);

        PostEntity updated = publishToPlatform(video, post.getPlatform(), settings, Optional.of(post));
        List<PostEntity> allPosts = postRepository.findByVideoId(video.getId());
        long publishedCount = allPosts.stream().filter(p -> p.getStatus() == PostStatus.PUBLISHED).count();
        long failedCount = allPosts.stream().filter(p -> p.getStatus() == PostStatus.FAILED).count();
        if (failedCount == 0 && publishedCount > 0) {
            video.setStatus(VideoStatus.POSTED);
            video.setErrorMessage(null);
            if (video.getPostedAt() == null) {
                video.setPostedAt(clock.instant());
            }
        } else if (publishedCount > 0) {
            video.setStatus(VideoStatus.PARTIAL);
        }
        videoRepository.save(video);

        String title = StringUtils.hasText(video.getProductName()) ? video.getProductName() : video.getStorageKey();
        if (updated.getStatus() == PostStatus.PUBLISHED) {
            String urlPart = StringUtils.hasText(updated.getPostUrl()) ? " (" + updated.getPostUrl() + ")" : "";
            notifier.sendAlert("Retry published on " + updated.getPlatform().name() + ": " + title + urlPart);
        } else {
            notifier.sendAlert("Retry FAILED on " + updated.getPlatform().name() + " for " + title
                    + ": " + truncate(updated.getErrorMessage(), 150));
        }

        return toPostResponse(updated);
    }

    public PageResponse<PostResponse> listPosts(int page, int size) {
        int clampedPage = Math.max(0, page);
        int clampedSize = Math.min(100, Math.max(1, size));
        Page<PostEntity> result = postRepository.findAllByOrderByPublishedAtDesc(PageRequest.of(clampedPage, clampedSize));
        List<PostResponse> items = result.getContent().stream().map(this::toPostResponse).toList();
        return new PageResponse<>(items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    private RunNowResponse executePublish(VideoEntity video, SettingsEntity settings, PostRunEntity run) {
        video.setStatus(VideoStatus.POSTING);
        videoRepository.save(video);

        websiteSyncHook.syncBeforePublish(video);

        List<Platform> targetPlatforms = resolveEnabledPlatforms(settings);
        if (targetPlatforms.isEmpty()) {
            video.setStatus(VideoStatus.FAILED);
            video.setQueuePosition(null);
            video.setErrorMessage("No platforms enabled in settings");
            videoRepository.save(video);
            reindexQueue();
            run.setStatus("FAILED");
            postRunRepository.save(run);
            String title = StringUtils.hasText(video.getProductName()) ? video.getProductName() : video.getStorageKey();
            notifier.sendAlert("Video NOT published (" + title + "): No platforms enabled in settings.");
            return new RunNowResponse(video.getId(), VideoStatus.FAILED, "No platforms enabled in settings.", List.of());
        }

        List<PostResponse> postResults = new ArrayList<>();
        int publishedCount = 0;
        List<String> failures = new ArrayList<>();
        for (Platform platform : targetPlatforms) {
            Optional<PostEntity> existing = postRepository.findByVideoIdAndPlatform(video.getId(), platform);
            PostEntity savedPost = publishToPlatform(video, platform, settings, existing);
            postResults.add(toPostResponse(savedPost));
            if (savedPost.getStatus() == PostStatus.PUBLISHED) {
                publishedCount++;
            } else {
                failures.add(platform.name() + ": " + savedPost.getErrorMessage());
            }
        }

        VideoStatus finalStatus;
        if (publishedCount == targetPlatforms.size()) {
            finalStatus = VideoStatus.POSTED;
            video.setPostedAt(clock.instant());
            video.setErrorMessage(null);
            run.setStatus("SUCCESS");
        } else if (publishedCount > 0) {
            finalStatus = VideoStatus.PARTIAL;
            video.setPostedAt(clock.instant());
            video.setErrorMessage(truncate(String.join("; ", failures), 500));
            run.setStatus("PARTIAL");
        } else {
            finalStatus = VideoStatus.FAILED;
            video.setErrorMessage(truncate(String.join("; ", failures), 500));
            run.setStatus("FAILED");
        }

        video.setStatus(finalStatus);
        video.setQueuePosition(null);
        videoRepository.save(video);
        postRunRepository.save(run);

        reindexQueue();
        String summary = formatPublishNotification(video, finalStatus, postResults);
        notifier.sendAlert(summary);
        checkLowQueueAlert(settings);

        return new RunNowResponse(video.getId(), finalStatus, summary, postResults);
    }

    private PostEntity publishToPlatform(
            VideoEntity video,
            Platform platform,
            SettingsEntity settings,
            Optional<PostEntity> existingOpt
    ) {
        PostEntity post = existingOpt.orElseGet(() -> {
            PostEntity p = new PostEntity();
            p.setId(UUID.randomUUID());
            p.setVideoId(video.getId());
            p.setPlatform(platform);
            p.setStatus(PostStatus.PENDING);
            p.setAttempts(0);
            return p;
        });

        if (post.getStatus() == PostStatus.PUBLISHED) {
            return post;
        }

        GeneratedCaption generated = resolveCaption(video, platform, settings);
        post.setTitle(generated.title());
        post.setCaption(generated.body());

        PlatformPublisher publisher = publishers.get(platform);
        if (publisher == null) {
            post.setStatus(PostStatus.FAILED);
            post.setErrorMessage("No publisher configured for " + platform);
            return postRepository.save(post);
        }

        String lastError = null;
        for (int attempt = 1; attempt <= MAX_PLATFORM_ATTEMPTS; attempt++) {
            post.setAttempts(post.getAttempts() + 1);
            try {
                PublishResult result = publisher.publish(video, generated);
                post.setPlatformPostId(result.platformPostId());
                post.setPostUrl(result.postUrl());
                post.setStatus(PostStatus.PUBLISHED);
                post.setErrorMessage(null);
                post.setPublishedAt(clock.instant());
                return postRepository.save(post);
            } catch (Exception ex) {
                lastError = truncate(ex.getMessage(), 500);
                log.warn("Publish to {} failed for video {} on attempt {}/{}: {}",
                        platform, video.getId(), attempt, MAX_PLATFORM_ATTEMPTS, lastError);
            }
        }

        post.setStatus(PostStatus.FAILED);
        post.setErrorMessage(lastError);
        return postRepository.save(post);
    }

    private GeneratedCaption resolveCaption(VideoEntity video, Platform platform, SettingsEntity settings) {
        switch (platform) {
            case INSTAGRAM -> {
                if (StringUtils.hasText(video.getIgCaption())) {
                    return new GeneratedCaption(null, video.getIgCaption().trim(), List.of());
                }
            }
            case FACEBOOK -> {
                if (StringUtils.hasText(video.getFbCaption())) {
                    return new GeneratedCaption(null, video.getFbCaption().trim(), List.of());
                }
            }
            case YOUTUBE -> {
                if (StringUtils.hasText(video.getYtTitle()) || StringUtils.hasText(video.getYtDescription())) {
                    String title = StringUtils.hasText(video.getYtTitle()) ? video.getYtTitle().trim() : null;
                    String desc = StringUtils.hasText(video.getYtDescription()) ? video.getYtDescription().trim() : "";
                    List<String> tags = video.getYtTags() != null ? video.getYtTags() : List.of();
                    return new GeneratedCaption(title, desc, tags);
                }
            }
        }
        return captionService.generate(video, platform, settings);
    }

    private void reindexQueue() {
        List<VideoEntity> remaining = videoRepository.findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        for (int i = 0; i < remaining.size(); i++) {
            VideoEntity v = remaining.get(i);
            if (!Integer.valueOf(i + 1).equals(v.getQueuePosition())) {
                v.setQueuePosition(i + 1);
                videoRepository.save(v);
            }
        }
    }

    private void checkLowQueueAlert(SettingsEntity settings) {
        long remaining = videoRepository.countByStatus(VideoStatus.APPROVED);
        if (remaining <= settings.getLowQueueThreshold()) {
            notifier.sendAlert("Low queue alert: only " + remaining + " approved video(s) left in queue.");
        }
    }

    private List<Platform> resolveEnabledPlatforms(SettingsEntity settings) {
        if (settings.getPlatformsEnabled() == null) {
            return List.of();
        }
        List<Platform> list = new ArrayList<>();
        for (String raw : settings.getPlatformsEnabled()) {
            try {
                list.add(Platform.valueOf(raw.trim().toUpperCase()));
            } catch (IllegalArgumentException ignored) {
                // Skip invalid entry.
            }
        }
        return list;
    }

    private String formatPublishNotification(VideoEntity video, VideoStatus status, List<PostResponse> posts) {
        String title = StringUtils.hasText(video.getProductName()) ? video.getProductName() : video.getStorageKey();
        String headline = switch (status) {
            case POSTED -> "Video published: " + title;
            case PARTIAL -> "Video partially published: " + title;
            case FAILED -> "Video NOT published: " + title;
            default -> "Post " + status.name() + ": " + title;
        };
        StringBuilder sb = new StringBuilder(headline);
        for (PostResponse p : posts) {
            sb.append("\n- ").append(p.platform().name()).append(": ").append(p.status().name());
            if (p.status() == PostStatus.PUBLISHED && StringUtils.hasText(p.postUrl())) {
                sb.append(" (").append(p.postUrl()).append(")");
            } else if (StringUtils.hasText(p.errorMessage())) {
                sb.append(" (").append(truncate(p.errorMessage(), 120)).append(")");
            }
        }
        return sb.toString();
    }

    private PostResponse toPostResponse(PostEntity entity) {
        return new PostResponse(
                entity.getId(),
                entity.getVideoId(),
                entity.getPlatform(),
                entity.getTitle(),
                entity.getCaption(),
                entity.getPlatformPostId(),
                entity.getPostUrl(),
                entity.getStatus(),
                entity.getAttempts(),
                entity.getErrorMessage(),
                entity.getPublishedAt()
        );
    }

    private String truncate(String msg, int maxLen) {
        if (!StringUtils.hasText(msg)) {
            return "Publishing failed";
        }
        return msg.length() > maxLen ? msg.substring(0, maxLen) : msg;
    }
}
