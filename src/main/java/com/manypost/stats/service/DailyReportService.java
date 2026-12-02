package com.manypost.stats.service;

import com.manypost.common.domain.VideoStatus;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.stats.dto.StatsSummaryResponse;
import com.manypost.stats.dto.StatsSummaryResponse.PlatformSummary;
import com.manypost.stats.dto.StatsSummaryResponse.TopPostItem;
import com.manypost.telegram.port.ReportTrigger;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

@Primary
@Service
public class DailyReportService implements ReportTrigger {

    private final StatsService statsService;
    private final SettingsService settingsService;
    private final VideoRepository videoRepository;
    private final Clock clock;
    private final LowViewInsightsService lowViewInsightsService;

    public DailyReportService(
            StatsService statsService,
            SettingsService settingsService,
            VideoRepository videoRepository,
            Clock clock
    ) {
        this(statsService, settingsService, videoRepository, clock, null);
    }

    @Autowired
    public DailyReportService(
            StatsService statsService,
            SettingsService settingsService,
            VideoRepository videoRepository,
            Clock clock,
            @Autowired(required = false) LowViewInsightsService lowViewInsightsService
    ) {
        this.statsService = statsService;
        this.settingsService = settingsService;
        this.videoRepository = videoRepository;
        this.clock = clock;
        this.lowViewInsightsService = lowViewInsightsService;
    }

    @Override
    public String sendReportNow() {
        statsService.collectRecentStats();
        return buildDailyReport();
    }

    @Override
    public String sendLowViewInsightsNow() {
        if (lowViewInsightsService == null) {
            return ReportTrigger.super.sendLowViewInsightsNow();
        }
        return lowViewInsightsService.collectAndBuildMorningReport();
    }

    public String buildDailyReport() {
        StatsSummaryResponse summary = statsService.getSummary(7);
        SettingsEntity settings = settingsService.getEntity();
        long approvedQueue = videoRepository.countByStatus(VideoStatus.APPROVED);
        long drafts = videoRepository.countByStatus(VideoStatus.DRAFT);

        StringBuilder sb = new StringBuilder();
        sb.append("Daily Many Post Report (").append(LocalDate.now(clock)).append(" IST)\n");
        sb.append("Last 7 days: ").append(summary.totalViews()).append(" views · ")
                .append(summary.totalLikes()).append(" likes · ")
                .append(summary.totalComments()).append(" comments (")
                .append(summary.totalPublishedPosts()).append(" posts)\n\n");

        for (PlatformSummary p : summary.platforms()) {
            sb.append(p.platform().name()).append(": ")
                    .append(p.views()).append(" views, ")
                    .append(p.likes()).append(" likes");
            if (p.followers() != null) {
                sb.append(" | Followers: ").append(p.followers());
                if (p.followerDelta() != null && p.followerDelta() != 0) {
                    sb.append(" (").append(p.followerDelta() > 0 ? "+" : "").append(p.followerDelta()).append(")");
                }
            }
            sb.append("\n");
        }

        if (!summary.topPosts().isEmpty()) {
            TopPostItem top = summary.topPosts().getFirst();
            sb.append("\nTop Post: ").append(top.title())
                    .append(" (").append(top.platform().name())
                    .append(", ").append(top.views()).append(" views)");
        }

        sb.append("\n\nQueue: ").append(approvedQueue).append(" approved, ")
                .append(drafts).append(" drafts | Status: ")
                .append(settings.isPaused() ? "PAUSED" : "RUNNING");
        return sb.toString();
    }
}
