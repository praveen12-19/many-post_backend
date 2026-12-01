package com.manypost.telegram.controller;

import com.manypost.common.config.AppProperties;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.service.TelegramUpdateHandler;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/telegram")
public class TelegramWebhookController {

    private static final String SECRET_HEADER = "X-Telegram-Bot-Api-Secret-Token";

    private final TelegramUpdateHandler updateHandler;
    private final AppProperties props;

    public TelegramWebhookController(TelegramUpdateHandler updateHandler, AppProperties props) {
        this.updateHandler = updateHandler;
        this.props = props;
    }

    @PostMapping("/webhook")
    public ResponseEntity<Void> receiveWebhook(
            @RequestHeader(value = SECRET_HEADER, required = false) String receivedSecret,
            @RequestBody TelegramUpdate update
    ) {
        String configuredSecret = props.telegram() != null ? props.telegram().webhookSecret() : null;
        if (StringUtils.hasText(configuredSecret)) {
            if (!StringUtils.hasText(receivedSecret) || !constantTimeEquals(configuredSecret.trim(), receivedSecret.trim())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            }
        }
        updateHandler.handle(update);
        return ResponseEntity.ok().build();
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }
}
