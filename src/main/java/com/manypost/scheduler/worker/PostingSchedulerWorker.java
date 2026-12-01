package com.manypost.scheduler.worker;

import com.manypost.common.config.AppProperties;
import com.manypost.posting.service.PublishingService;
import com.manypost.scheduler.repository.PostRunRepository;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PostingSchedulerWorker {

    private static final Logger log = LoggerFactory.getLogger(PostingSchedulerWorker.class);
    private static final long CATCHUP_WINDOW_MINUTES = 120L;

    private final SettingsService settingsService;
    private final PostRunRepository postRunRepository;
    private final PublishingService publishingService;
    private final AppProperties props;
    private final Clock clock;

    public PostingSchedulerWorker(
            SettingsService settingsService,
            PostRunRepository postRunRepository,
            PublishingService publishingService,
            AppProperties props,
            Clock clock
    ) {
        this.settingsService = settingsService;
        this.postRunRepository = postRunRepository;
        this.publishingService = publishingService;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000)
    public void tick() {
        if (props.scheduler() != null && !props.scheduler().enabled()) {
            return;
        }
        SettingsEntity settings = settingsService.getEntity();
        if (settings.isPaused()) {
            return;
        }

        LocalDate todayIst = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        List<String> slots = settingsService.computeTodaySlots(settings, todayIst, nowIst);

        for (String slot : slots) {
            LocalTime slotTime = LocalTime.parse(slot.trim());
            long minutesPast = ChronoUnit.MINUTES.between(slotTime, nowIst);
            if (minutesPast >= 0 && minutesPast <= CATCHUP_WINDOW_MINUTES
                    && !postRunRepository.existsByRunDateAndSlot(todayIst, slot)) {
                try {
                    publishingService.publishSlot(todayIst, slot);
                } catch (Exception ex) {
                    log.warn("Scheduled publish failed for {} {}: {}", todayIst, slot, ex.getMessage());
                }
                return;
            }
        }
    }
}
