package com.manypost.stats.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.AiClient;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.stats.entity.PostEntity;
import com.manypost.stats.entity.PostStatEntity;
import com.manypost.stats.repository.PostRepository;
import com.manypost.stats.repository.PostStatRepository;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Collects fresh multi-platform performance data and diagnoses why recent videos
 * received low views across YouTube, Instagram, and Facebook for morning Telegram updates.
 */
@Service
public class LowViewInsightsService {

    private static final Logger log = LoggerFactory.getLogger(LowViewInsightsService.class);
    private static final List<Platform> ORDERED_PLATFORMS = List.of(
            Platform.YOUTUBE,
            Platform.INSTAGRAM,
            Platform.FACEBOOK
    );
    private static final long MIN_BASELINE_LOW_VIEWS = 200L;
    private static final long MIN_POST_AGE_HOURS = 3L;
    private static final int TELEGRAM_SAFE_MAX_LEN = 3900;
    private static final Pattern HASHTAG_PATTERN = Pattern.compile("#[A-Za-z0-9_]+");
    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");

    private final StatsService statsService;
    private final PostRepository postRepository;
    private final PostStatRepository postStatRepository;
    private final VideoRepository videoRepository;
    private final AiClient aiClient;
    private final PromptTemplateLoader promptLoader;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public LowViewInsightsService(
            StatsService statsService,
            PostRepository postRepository,
            PostStatRepository postStatRepository,
            VideoRepository videoRepository,
            @Autowired(required = false) AiClient aiClient,
            @Autowired(required = false) PromptTemplateLoader promptLoader,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.statsService = statsService;
        this.postRepository = postRepository;
        this.postStatRepository = postStatRepository;
        this.videoRepository = videoRepository;
        this.aiClient = aiClient;
        this.promptLoader = promptLoader;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Refreshes recent metrics from all 3 platforms, diagnoses low-view posts, and formats a Telegram report. */
    public String collectAndBuildMorningReport() {
        try {
            statsService.collectRecentStats();
        } catch (Exception ex) {
            log.warn("Morning stats collection had partial failure: {}", ex.getMessage());
        }
        return buildMorningReport();
    }

    /** Builds the low-view diagnosis report from stored stats across YouTube, Instagram, and Facebook. */
    public String buildMorningReport() {
        Instant now = clock.instant();
        Instant lookback14d = now.minus(14, ChronoUnit.DAYS);
        Instant lookback30d = now.minus(30, ChronoUnit.DAYS);

        List<PostEntity> publishedPosts = postRepository.findByStatusAndPublishedAtAfter(PostStatus.PUBLISHED, lookback14d);
        int windowDays = 14;
        if (publishedPosts.isEmpty()) {
            publishedPosts = postRepository.findByStatusAndPublishedAtAfter(PostStatus.PUBLISHED, lookback30d);
            windowDays = 30;
        }

        List<PostEntity> recentFailed = findRecentFailedPosts(now.minus(7, ChronoUnit.DAYS));
        Map<UUID, VideoEntity> videosById = loadVideos(publishedPosts, recentFailed);
        Map<UUID, PostStatEntity> latestStatsByPost = loadLatestStats(publishedPosts);

        Map<Platform, PlatformReport> reportsByPlatform = new EnumMap<>(Platform.class);
        for (Platform platform : ORDERED_PLATFORMS) {
            reportsByPlatform.put(
                    platform,
                    analyzePlatform(platform, publishedPosts, recentFailed, videosById, latestStatsByPost, now)
            );
        }

        AiRecommendations aiAdvice = generateAiAdvice(reportsByPlatform, windowDays);
        return formatTelegramReport(reportsByPlatform, aiAdvice, windowDays, LocalDate.now(clock));
    }

    private List<PostEntity> findRecentFailedPosts(Instant createdCutoff) {
        List<PostEntity> failed = new ArrayList<>();
        for (PostEntity post : postRepository.findAll()) {
            if (post.getStatus() == PostStatus.FAILED) {
                failed.add(post);
            }
        }
        if (failed.isEmpty()) {
            return List.of();
        }
        return failed.stream()
                .filter(p -> p.getPublishedAt() == null || p.getPublishedAt().isAfter(createdCutoff))
                .toList();
    }

    private Map<UUID, VideoEntity> loadVideos(List<PostEntity> published, List<PostEntity> failed) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (PostEntity p : published) {
            if (p.getVideoId() != null) {
                ids.add(p.getVideoId());
            }
        }
        for (PostEntity p : failed) {
            if (p.getVideoId() != null) {
                ids.add(p.getVideoId());
            }
        }
        Map<UUID, VideoEntity> map = new HashMap<>();
        for (UUID id : ids) {
            videoRepository.findById(id).ifPresent(v -> map.put(id, v));
        }
        return map;
    }

    private Map<UUID, PostStatEntity> loadLatestStats(List<PostEntity> posts) {
        List<UUID> postIds = posts.stream().map(PostEntity::getId).filter(id -> id != null).toList();
        if (postIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, PostStatEntity> latest = new HashMap<>();
        for (PostStatEntity stat : postStatRepository.findByPostIdInOrderByCollectedAtAsc(postIds)) {
            latest.put(stat.getPostId(), stat);
        }
        return latest;
    }

    private PlatformReport analyzePlatform(
            Platform platform,
            List<PostEntity> allPublished,
            List<PostEntity> allFailed,
            Map<UUID, VideoEntity> videosById,
            Map<UUID, PostStatEntity> latestStats,
            Instant now
    ) {
        List<PostSnapshot> posts = allPublished.stream()
                .filter(p -> p.getPlatform() == platform)
                .map(p -> toSnapshot(p, videosById.get(p.getVideoId()), latestStats.get(p.getId()), now))
                .toList();
        List<PostEntity> failed = allFailed.stream()
                .filter(p -> p.getPlatform() == platform)
                .toList();

        if (posts.isEmpty()) {
            return new PlatformReport(
                    platform, 0, failed.size(), 0L, 0L, null, List.of(),
                    failed.isEmpty()
                            ? List.of("No published posts in lookback window.")
                            : List.of("Publish failures blocked posts (" + summarizeFailureReasons(failed) + ")."),
                    defaultPlatformAction(platform, failed.size(), List.of(), null, posts)
            );
        }

        List<Long> sortedViews = posts.stream().map(PostSnapshot::views).sorted().toList();
        long avgViews = Math.round(posts.stream().mapToLong(PostSnapshot::views).average().orElse(0));
        long medianViews = sortedViews.get(sortedViews.size() / 2);
        long lowThreshold = Math.max(MIN_BASELINE_LOW_VIEWS, Math.round(medianViews * 0.6));

        PostSnapshot best = posts.stream().max(Comparator.comparingLong(PostSnapshot::views)).orElse(null);

        List<LowPostFinding> lowPosts = posts.stream()
                .filter(s -> s.ageHours() >= MIN_POST_AGE_HOURS && s.views() < lowThreshold)
                .sorted(Comparator.comparingLong(PostSnapshot::views))
                .map(s -> new LowPostFinding(s, diagnoseReasons(platform, s, best, lowThreshold)))
                .toList();

        Set<String> summaryReasons = new LinkedHashSet<>();
        if (!failed.isEmpty()) {
            summaryReasons.add(failed.size() + " publish failure(s): " + summarizeFailureReasons(failed));
        }
        for (LowPostFinding finding : lowPosts) {
            summaryReasons.addAll(finding.reasons());
        }
        if (lowPosts.isEmpty() && posts.stream().anyMatch(p -> p.ageHours() < MIN_POST_AGE_HOURS)) {
            summaryReasons.add("Newest post is <3h old (still in early distribution).");
        }
        if (summaryReasons.isEmpty()) {
            summaryReasons.add("All mature posts beat the " + lowThreshold + " view baseline.");
        }

        String action = defaultPlatformAction(platform, failed.size(), lowPosts, best, posts);
        return new PlatformReport(
                platform,
                posts.size(),
                failed.size(),
                avgViews,
                lowThreshold,
                best,
                lowPosts,
                new ArrayList<>(summaryReasons),
                action
        );
    }

    private PostSnapshot toSnapshot(PostEntity post, VideoEntity video, PostStatEntity stat, Instant now) {
        long views = stat != null && stat.getViews() != null ? stat.getViews() : 0L;
        long likes = stat != null && stat.getLikes() != null ? stat.getLikes() : 0L;
        long comments = stat != null && stat.getComments() != null ? stat.getComments() : 0L;
        long shares = stat != null && stat.getShares() != null ? stat.getShares() : 0L;
        long saves = stat != null && stat.getSaves() != null ? stat.getSaves() : 0L;
        long ageHours = post.getPublishedAt() != null
                ? Math.max(0L, Duration.between(post.getPublishedAt(), now).toHours())
                : 0L;
        Integer istHour = post.getPublishedAt() != null
                ? post.getPublishedAt().atZone(IST_ZONE).getHour()
                : null;
        double durationSec = video != null && video.getDurationSec() != null
                ? video.getDurationSec().doubleValue()
                : -1.0;

        String title = StringUtils.hasText(post.getTitle())
                ? post.getTitle().trim()
                : (video != null && StringUtils.hasText(video.getProductName())
                        ? video.getProductName().trim()
                        : post.getPlatform().name() + " post");

        int hashtagCount = countHashtags(post.getCaption());
        double engagementPct = views > 0
                ? ((likes + comments + shares + saves) * 100.0) / views
                : 0.0;

        return new PostSnapshot(
                title, views, likes, comments, shares, saves,
                engagementPct, ageHours, istHour, durationSec,
                post.getTitle(), post.getCaption(), hashtagCount
        );
    }

    private List<String> diagnoseReasons(
            Platform platform,
            PostSnapshot post,
            PostSnapshot best,
            long threshold
    ) {
        List<String> reasons = new ArrayList<>();
        if (post.views() == 0) {
            reasons.add("0 recorded views (check Reel visibility, processing status, or API sync)");
        } else if (post.engagementPct() >= 4.0) {
            reasons.add(String.format(
                    "High engagement (%.1f%%) despite low reach -> good product, improve hook/hashtags/post timing",
                    post.engagementPct()
            ));
        } else {
            reasons.add(String.format(
                    "Low engagement (%.1f%%) -> weak first 2s hook or caption curiosity",
                    post.engagementPct()
            ));
        }

        if (post.durationSec() > 35.0) {
            reasons.add(String.format("Long video (%.0fs > 35s) risks early viewer drop-off", post.durationSec()));
        } else if (post.durationSec() > 0 && post.durationSec() < 7.0) {
            reasons.add(String.format("Too short (%.0fs < 7s) for loop/watch-time signals", post.durationSec()));
        }

        if (platform == Platform.YOUTUBE) {
            if (!StringUtils.hasText(post.rawTitle()) || !post.rawTitle().contains("#Shorts")) {
                reasons.add("Title missing #Shorts tag for Shorts feed classification");
            } else if (post.rawTitle().length() > 65) {
                reasons.add("YouTube title >65 chars gets truncated on mobile");
            }
        }

        if (post.hashtagCount() == 0) {
            reasons.add("No hashtags found for topic discovery");
        } else if (post.hashtagCount() > 6) {
            reasons.add("Too many hashtags (" + post.hashtagCount() + ") can dilute niche relevance");
        }

        if (best != null
                && best.views() >= threshold * 2
                && best.istHour() != null
                && post.istHour() != null
                && !best.istHour().equals(post.istHour())) {
            reasons.add(String.format("Posted at %02d:00 IST vs top post slot %02d:00 IST", post.istHour(), best.istHour()));
        }

        return reasons;
    }

    private String defaultPlatformAction(
            Platform platform,
            int failedCount,
            List<LowPostFinding> lowPosts,
            PostSnapshot best,
            List<PostSnapshot> allPosts
    ) {
        if (failedCount > 0) {
            return "Fix " + platform.name() + " publish token/permissions first (" + failedCount + " failed post(s)).";
        }
        if (allPosts.isEmpty()) {
            return "No recent posts on " + platform.name() + "; queue approved videos to start collecting baseline data.";
        }
        if (lowPosts.isEmpty()) {
            return best != null
                    ? String.format("Performing steadily (best: %d views). Replicate %s's opening hook and format.", best.views(), shortTitle(best.title(), 32))
                    : "Performing above baseline; keep current format consistent.";
        }
        boolean hasLongVideo = lowPosts.stream().anyMatch(f -> f.post().durationSec() > 35.0);
        boolean hasZeroOrLowViews = lowPosts.stream().allMatch(f -> f.post().engagementPct() < 4.0);
        if (hasLongVideo) {
            return "Trim cuts under 20-25s and front-load the outfit reveal in the first 2 seconds.";
        }
        if (hasZeroOrLowViews) {
            return platform == Platform.YOUTUBE
                    ? "Keep Shorts title under 60 chars with a curiosity hook + #Shorts and stronger first-frame visual."
                    : "Use a stronger 2-second movement/try-on hook + 3-5 clear, product-relevant hashtags.";
        }
        return best != null && best.istHour() != null
                ? String.format("Viewers engage well when reached; test shifting slot closer to %02d:00 IST and tighten cover frame.", best.istHour())
                : "Engagement is healthy when seen; test an evening IST slot and clearer product cover frame.";
    }

    private AiRecommendations generateAiAdvice(Map<Platform, PlatformReport> reports, int windowDays) {
        boolean anyLowOrFail = reports.values().stream()
                .anyMatch(r -> !r.lowPosts().isEmpty() || r.failedCount() > 0 || r.postCount() > 0);
        if (!anyLowOrFail || aiClient == null || promptLoader == null) {
            return null;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("windowDays", windowDays);
            List<Map<String, Object>> platformPayloads = new ArrayList<>();
            for (Platform platform : ORDERED_PLATFORMS) {
                PlatformReport r = reports.get(platform);
                Map<String, Object> pMap = new LinkedHashMap<>();
                pMap.put("platform", platform.name());
                pMap.put("publishedPosts", r.postCount());
                pMap.put("failedPosts", r.failedCount());
                pMap.put("avgViews", r.avgViews());
                pMap.put("lowViewThreshold", r.lowThreshold());
                if (r.bestPost() != null) {
                    pMap.put("topPost", Map.of(
                            "title", shortTitle(r.bestPost().title(), 45),
                            "views", r.bestPost().views(),
                            "engagementPct", Math.round(r.bestPost().engagementPct() * 10.0) / 10.0,
                            "durationSec", r.bestPost().durationSec(),
                            "istHour", r.bestPost().istHour() != null ? r.bestPost().istHour() : -1
                    ));
                }
                List<Map<String, Object>> lowItems = r.lowPosts().stream().limit(3).map(f -> Map.<String, Object>of(
                        "title", shortTitle(f.post().title(), 45),
                        "views", f.post().views(),
                        "likes", f.post().likes(),
                        "comments", f.post().comments(),
                        "saves", f.post().saves(),
                        "shares", f.post().shares(),
                        "durationSec", f.post().durationSec(),
                        "reasons", f.reasons()
                )).toList();
                pMap.put("lowPosts", lowItems);
                pMap.put("detectedSignals", r.summaryReasons());
                platformPayloads.add(pMap);
            }
            payload.put("platforms", platformPayloads);

            String prompt = promptLoader.getTemplate("low-view-insights.txt")
                    .replace("{{ANALYSIS_DATA}}", objectMapper.writeValueAsString(payload));
            String json = aiClient.generateJson(prompt);
            JsonNode root = objectMapper.readTree(json);
            List<String> fixes = new ArrayList<>();
            if (root.path("productionFixes").isArray()) {
                for (JsonNode n : root.path("productionFixes")) {
                    if (n.isTextual() && StringUtils.hasText(n.asText())) {
                        fixes.add(n.asText().trim());
                    }
                }
            }
            return new AiRecommendations(
                    textOrNull(root.path("youtubeAction")),
                    textOrNull(root.path("instagramAction")),
                    textOrNull(root.path("facebookAction")),
                    fixes
            );
        } catch (Exception ex) {
            log.warn("AI low-view synthesis unavailable; using deterministic insights: {}", ex.getMessage());
            return null;
        }
    }

    private String formatTelegramReport(
            Map<Platform, PlatformReport> reports,
            AiRecommendations aiAdvice,
            int windowDays,
            LocalDate dateIst
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("📊 10 AM Low-View Insights (").append(dateIst).append(" IST)\n");
        sb.append("Window: Last ").append(windowDays).append(" days · All 3 Platforms\n\n");

        for (Platform platform : ORDERED_PLATFORMS) {
            PlatformReport r = reports.get(platform);
            sb.append("▸ ").append(platformLabel(platform));
            if (r.postCount() == 0) {
                sb.append(": 0 posts");
                if (r.failedCount() > 0) {
                    sb.append(" (").append(r.failedCount()).append(" failed)");
                }
                sb.append("\n");
            } else {
                sb.append(": ").append(r.postCount()).append(" posts · avg ")
                        .append(r.avgViews()).append(" views · ")
                        .append(r.lowPosts().size()).append(" low (<").append(r.lowThreshold()).append(")");
                if (r.failedCount() > 0) {
                    sb.append(" · ").append(r.failedCount()).append(" failed");
                }
                sb.append("\n");
            }

            if (r.bestPost() != null) {
                sb.append("  Top: ").append(shortTitle(r.bestPost().title(), 36))
                        .append(" (").append(r.bestPost().views()).append(" views)\n");
            }

            int shown = 0;
            for (LowPostFinding low : r.lowPosts()) {
                if (shown >= 2) {
                    break;
                }
                sb.append("  Low: ").append(shortTitle(low.post().title(), 34))
                        .append(" (").append(low.post().views()).append(" views) — ")
                        .append(String.join("; ", low.reasons().stream().limit(3).toList()))
                        .append("\n");
                shown++;
            }

            if (r.lowPosts().isEmpty() && !r.summaryReasons().isEmpty()) {
                sb.append("  Note: ").append(r.summaryReasons().getFirst()).append("\n");
            }

            String action = resolvePlatformAction(platform, r, aiAdvice);
            if (StringUtils.hasText(action)) {
                sb.append("  Fix: ").append(action).append("\n");
            }
            sb.append("\n");
        }

        List<String> productionFixes = resolveProductionFixes(reports, aiAdvice);
        if (!productionFixes.isEmpty()) {
            sb.append("🛠 Production Updates to Consider:\n");
            int idx = 1;
            for (String fix : productionFixes.stream().limit(3).toList()) {
                sb.append(idx++).append(". ").append(fix).append("\n");
            }
        }

        String text = sb.toString().trim();
        if (text.length() > TELEGRAM_SAFE_MAX_LEN) {
            return text.substring(0, TELEGRAM_SAFE_MAX_LEN - 3).trim() + "...";
        }
        return text;
    }

    private String resolvePlatformAction(Platform platform, PlatformReport report, AiRecommendations aiAdvice) {
        if (aiAdvice != null) {
            String candidate = switch (platform) {
                case YOUTUBE -> aiAdvice.youtubeAction();
                case INSTAGRAM -> aiAdvice.instagramAction();
                case FACEBOOK -> aiAdvice.facebookAction();
            };
            if (StringUtils.hasText(candidate)) {
                return candidate;
            }
        }
        return report.fallbackAction();
    }

    private List<String> resolveProductionFixes(Map<Platform, PlatformReport> reports, AiRecommendations aiAdvice) {
        if (aiAdvice != null && !aiAdvice.productionFixes().isEmpty()) {
            return aiAdvice.productionFixes();
        }
        Set<String> fixes = new LinkedHashSet<>();
        boolean anyMissingShorts = reports.get(Platform.YOUTUBE).lowPosts().stream()
                .anyMatch(f -> f.post().rawTitle() == null || !f.post().rawTitle().contains("#Shorts"));
        boolean anyLong = reports.values().stream()
                .flatMap(r -> r.lowPosts().stream())
                .anyMatch(f -> f.post().durationSec() > 35.0);
        boolean anyZeroViews = reports.values().stream()
                .flatMap(r -> r.lowPosts().stream())
                .anyMatch(f -> f.post().views() == 0);

        if (anyLong) {
            fixes.add("Keep Reels/Shorts crisp (15-25s) with outfit transition or price/look hook in first 2s.");
        }
        if (anyMissingShorts) {
            fixes.add("Ensure YouTube titles stay concise (<60 chars) with #Shorts for Shorts shelf pickup.");
        }
        if (anyZeroViews) {
            fixes.add("Verify platform tokens & cover frame visibility for 0-view posts in Posts/Settings.");
        }
        if (fixes.isEmpty()) {
            fixes.add("Test peak evening IST slots (18:30-20:30 IST) and compare top-performing hooks across all 3 platforms.");
        }
        return new ArrayList<>(fixes);
    }

    private String platformLabel(Platform platform) {
        return switch (platform) {
            case YOUTUBE -> "YouTube Shorts";
            case INSTAGRAM -> "Instagram Reels";
            case FACEBOOK -> "Facebook Reels";
        };
    }

    private int countHashtags(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        Matcher m = HASHTAG_PATTERN.matcher(text);
        int count = 0;
        while (m.find()) {
            count++;
        }
        return count;
    }

    private String summarizeFailureReasons(List<PostEntity> failed) {
        return failed.stream()
                .map(PostEntity::getErrorMessage)
                .filter(StringUtils::hasText)
                .map(s -> shortTitle(s.replaceAll("\\s+", " ").trim(), 60))
                .distinct()
                .limit(2)
                .reduce((a, b) -> a + "; " + b)
                .orElse("unknown publish error");
    }

    private String shortTitle(String raw, int maxLen) {
        if (!StringUtils.hasText(raw)) {
            return "-";
        }
        String trimmed = raw.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen - 3).trim() + "...";
    }

    private String textOrNull(JsonNode node) {
        return node != null && node.isTextual() && StringUtils.hasText(node.asText())
                ? node.asText().trim()
                : null;
    }

    private record PostSnapshot(
            String title,
            long views,
            long likes,
            long comments,
            long shares,
            long saves,
            double engagementPct,
            long ageHours,
            Integer istHour,
            double durationSec,
            String rawTitle,
            String caption,
            int hashtagCount
    ) {}

    private record LowPostFinding(PostSnapshot post, List<String> reasons) {}

    private record PlatformReport(
            Platform platform,
            int postCount,
            int failedCount,
            long avgViews,
            long lowThreshold,
            PostSnapshot bestPost,
            List<LowPostFinding> lowPosts,
            List<String> summaryReasons,
            String fallbackAction
    ) {}

    private record AiRecommendations(
            String youtubeAction,
            String instagramAction,
            String facebookAction,
            List<String> productionFixes
    ) {}
}
