package com.manypost.stats.controller;

import com.manypost.stats.dto.PostStatsDetailResponse;
import com.manypost.stats.dto.StatsSummaryResponse;
import com.manypost.stats.dto.VideoStatsOverview;
import com.manypost.stats.service.StatsService;
import com.manypost.stats.service.StatsService.CollectResult;
import com.manypost.stats.service.VideoAnalyticsService;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final StatsService statsService;
    private final VideoAnalyticsService videoAnalyticsService;

    public StatsController(StatsService statsService) {
        this(statsService, null);
    }

    @Autowired
    public StatsController(StatsService statsService, VideoAnalyticsService videoAnalyticsService) {
        this.statsService = statsService;
        this.videoAnalyticsService = videoAnalyticsService;
    }

    @GetMapping("/summary")
    public StatsSummaryResponse getSummary(@RequestParam(defaultValue = "7") int days) {
        return statsService.getSummary(days);
    }

    @GetMapping("/videos")
    public List<VideoStatsOverview> getVideosOverview() {
        return videoAnalyticsService != null ? videoAnalyticsService.getAllVideosOverview() : List.of();
    }

    @GetMapping("/posts/{postId}")
    public PostStatsDetailResponse getPostStats(@PathVariable UUID postId) {
        return statsService.getPostStats(postId);
    }

    @PostMapping("/collect")
    public CollectResult collectNow() {
        return statsService.collectRecentStats();
    }
}
