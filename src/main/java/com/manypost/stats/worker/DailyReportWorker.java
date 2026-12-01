package com.manypost.stats.worker;

import com.manypost.common.config.AppProperties;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.stats.service.DailyReportService;
import com.manypost.stats.service.StatsService;
import com.manypost.telegram.service.Notifier;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DailyReportWorker {

    private static final Logger log = LoggerFactory.getLogger(DailyReportWorker.class);
    private static final long REPORT_WINDOW_MINUTES = 60L;

    private final SettingsService settingsService;
    private final StatsService statsService;
    private final DailyReportService dailyReportService;
    private final Notifier notifier;
    private final AppProperties props;
    private final Clock clock;
    private final AtomicReference<LocalDate> lastSentDate = new AtomicReference<>();

    public DailyReportWorker(
            SettingsService settingsService,
            StatsService statsService,
            DailyReportService dailyReportService,
            Notifier notifier,
            AppProperties props,
            Clock clock
    ) {
        this.settingsService = settingsService;
        this.statsService = statsService;
        this.dailyReportService = dailyReportService;
        this.notifier = notifier;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000)
    public void tick() {
        if (props.scheduler() != null && !props.scheduler().enabled()) {
            return;
        }
        LocalDate todayIst = LocalDate.now(clock);
        if (todayIst.equals(lastSentDate.get())) {
            return;
        }

        SettingsEntity settings = settingsService.getEntity();
        LocalTime reportTime = LocalTime.parse(settings.getReportTime().trim());
        LocalTime nowIst = LocalTime.now(clock);
        long minutesPast = ChronoUnit.MINUTES.between(reportTime, nowIst);
        if (minutesPast >= 0 && minutesPast <= REPORT_WINDOW_MINUTES) {
            try {
                statsService.collectRecentStats();
                String report = dailyReportService.buildDailyReport();
                notifier.sendAlert(report);
                lastSentDate.set(todayIst);
            } catch (Exception ex) {
                log.warn("Failed sending daily report: {}", ex.getMessage());
            }
        }
    }
}
