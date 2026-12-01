package com.manypost.stats.controller;

import com.manypost.stats.dto.PostStatsDetailResponse;
import com.manypost.stats.dto.StatsSummaryResponse;
import com.manypost.stats.service.StatsService;
import com.manypost.stats.service.StatsService.CollectResult;
import java.util.UUID;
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

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/summary")
    public StatsSummaryResponse getSummary(@RequestParam(defaultValue = "7") int days) {
        return statsService.getSummary(days);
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
