package com.manypost.telegram.worker;

import com.manypost.common.config.AppProperties;
import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.service.TelegramUpdateHandler;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class TelegramPollingWorker {

    private static final Logger log = LoggerFactory.getLogger(TelegramPollingWorker.class);

    private final TelegramGateway telegram;
    private final TelegramUpdateHandler updateHandler;
    private final AppProperties props;
    private long nextOffset = 0;

    public TelegramPollingWorker(
            TelegramGateway telegram,
            TelegramUpdateHandler updateHandler,
            AppProperties props
    ) {
        this.telegram = telegram;
        this.updateHandler = updateHandler;
        this.props = props;
    }

    @Scheduled(fixedDelay = 3_000)
    public void pollUpdates() {
        if (!shouldPoll()) {
            return;
        }
        List<TelegramUpdate> updates = telegram.getUpdates(nextOffset, 0);
        for (TelegramUpdate update : updates) {
            try {
                updateHandler.handle(update);
            } catch (Exception ex) {
                log.warn("Failed processing Telegram update {}: {}", update.updateId(), ex.getMessage());
            } finally {
                if (update.updateId() >= nextOffset) {
                    nextOffset = update.updateId() + 1;
                }
            }
        }
    }

    private boolean shouldPoll() {
        if (!telegram.isConfigured() || props.telegram() == null) {
            return false;
        }
        if (!props.telegram().pollingEnabled()) {
            return false;
        }
        String mode = props.telegram().mode();
        return mode == null || mode.isBlank() || "polling".equalsIgnoreCase(mode.trim());
    }
}
