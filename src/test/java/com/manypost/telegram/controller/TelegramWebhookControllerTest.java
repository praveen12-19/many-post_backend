package com.manypost.telegram.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.manypost.common.config.AppProperties;
import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramChat;
import com.manypost.telegram.dto.TelegramDtos.TelegramMessage;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.service.TelegramUpdateHandler;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class TelegramWebhookControllerTest {

    @Test
    void receiveWebhook_enforcesSecretTokenHeaderWhenConfigured() {
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null,
                new AppProperties.Telegram("bot-token", "12345", "webhook", "my-secret", false)
        );
        List<String> messages = new ArrayList<>();
        TelegramGateway gateway = new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "12345"; }
            @Override public void sendMessage(String chatId, String text) { messages.add(text); }
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {}
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        };
        TelegramUpdateHandler handler = new TelegramUpdateHandler(
                gateway, null, null, null, null, null,
                () -> "ok", () -> "ok", java.time.Clock.systemUTC()
        );
        TelegramWebhookController controller = new TelegramWebhookController(handler, props);
        TelegramUpdate helpUpdate = new TelegramUpdate(
                1L,
                new TelegramMessage(10L, new TelegramChat(12345L, "private"), "/help"),
                null
        );

        ResponseEntity<Void> missingSecret = controller.receiveWebhook(null, helpUpdate);
        assertEquals(HttpStatus.FORBIDDEN, missingSecret.getStatusCode());
        assertTrue(messages.isEmpty());

        ResponseEntity<Void> wrongSecret = controller.receiveWebhook("wrong", helpUpdate);
        assertEquals(HttpStatus.FORBIDDEN, wrongSecret.getStatusCode());

        ResponseEntity<Void> valid = controller.receiveWebhook("my-secret", helpUpdate);
        assertEquals(HttpStatus.OK, valid.getStatusCode());
        assertEquals(1, messages.size());
        assertTrue(messages.getFirst().contains("/posts"));
    }
}
