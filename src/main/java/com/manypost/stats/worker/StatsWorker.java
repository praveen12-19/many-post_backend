package com.manypost.stats.worker;

import com.manypost.common.config.AppProperties;
import com.manypost.stats.service.StatsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class StatsWorker {

    private static final Logger log = LoggerFactory.getLogger(StatsWorker.class);

    private final StatsService statsService;
    private final AppProperties props;

    public StatsWorker(StatsService statsService, AppProperties props) {
        this.statsService = statsService;
        this.props = props;
    }

    @Scheduled(fixedDelay = 14_400_000L, initialDelay = 120_000L)
    public void collectPeriodically() {
        if (props.scheduler() != null && !props.scheduler().enabled()) {
            return;
        }
        try {
            statsService.collectRecentStats();
        } catch (Exception ex) {
            log.warn("Scheduled stats collection failed: {}", ex.getMessage());
        }
    }
}
