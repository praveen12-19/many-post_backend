package com.manypost.stats.worker;

import com.manypost.common.config.AppProperties;
import com.manypost.stats.service.LowViewInsightsService;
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

/**
 * Fixed daily scheduler that sends a morning low-view root-cause report for all platforms
 * to Telegram every day at 10:00 AM IST.
 */
@Component
public class MorningInsightsWorker {

    private static final Logger log = LoggerFactory.getLogger(MorningInsightsWorker.class);
    static final LocalTime FIXED_MORNING_TIME_IST = LocalTime.of(10, 0);
    private static final long REPORT_WINDOW_MINUTES = 60L;

    private final LowViewInsightsService insightsService;
    private final Notifier notifier;
    private final AppProperties props;
    private final Clock clock;
    private final AtomicReference<LocalDate> lastSentDate = new AtomicReference<>();

    public MorningInsightsWorker(
            LowViewInsightsService insightsService,
            Notifier notifier,
            AppProperties props,
            Clock clock
    ) {
        this.insightsService = insightsService;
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

        LocalTime nowIst = LocalTime.now(clock);
        long minutesPast = ChronoUnit.MINUTES.between(FIXED_MORNING_TIME_IST, nowIst);
        if (minutesPast >= 0 && minutesPast <= REPORT_WINDOW_MINUTES) {
            try {
                String report = insightsService.collectAndBuildMorningReport();
                notifier.sendAlert(report);
                lastSentDate.set(todayIst);
            } catch (Exception ex) {
                log.warn("Failed sending 10 AM morning low-view insights: {}", ex.getMessage());
            }
        }
    }
}
