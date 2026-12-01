package com.manypost.telegram.client;

import com.manypost.common.config.AppProperties;
import com.manypost.telegram.dto.TelegramDtos.GetUpdatesResponse;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class TelegramClient implements TelegramGateway {

    private static final Logger log = LoggerFactory.getLogger(TelegramClient.class);
    private static final String DEFAULT_BASE_URL = "https://api.telegram.org";

    private final RestClient restClient;
    private final AppProperties props;

    @Autowired
    public TelegramClient(RestClient.Builder restClientBuilder, AppProperties props) {
        this(buildDefaultClient(restClientBuilder), props);
    }

    TelegramClient(RestClient restClient, AppProperties props) {
        this.restClient = restClient;
        this.props = props;
    }

    private static RestClient buildDefaultClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(35));
        return builder
                .baseUrl(DEFAULT_BASE_URL)
                .requestFactory(factory)
                .build();
    }

    @Override
    public boolean isConfigured() {
        return props.telegram() != null
                && StringUtils.hasText(props.telegram().botToken())
                && StringUtils.hasText(props.telegram().ownerChatId());
    }

    @Override
    public String ownerChatId() {
        if (props.telegram() == null || !StringUtils.hasText(props.telegram().ownerChatId())) {
            return null;
        }
        return props.telegram().ownerChatId().trim();
    }

    @Override
    public void sendMessage(String chatId, String text) {
        if (!hasToken() || !StringUtils.hasText(chatId) || !StringUtils.hasText(text)) {
            return;
        }
        postJson("sendMessage", Map.of(
                "chat_id", chatId,
                "text", text
        ));
    }

    @Override
    public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {
        if (!hasToken() || !StringUtils.hasText(chatId) || !StringUtils.hasText(text)) {
            return;
        }
        List<List<Map<String, String>>> keyboardRows = new ArrayList<>();
        if (rows != null) {
            for (List<InlineButton> row : rows) {
                List<Map<String, String>> mappedRow = new ArrayList<>();
                for (InlineButton btn : row) {
                    mappedRow.add(Map.of(
                            "text", btn.text(),
                            "callback_data", btn.callbackData()
                    ));
                }
                keyboardRows.add(mappedRow);
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", chatId);
        body.put("text", text);
        body.put("reply_markup", Map.of("inline_keyboard", keyboardRows));
        postJson("sendMessage", body);
    }

    @Override
    public void sendPhoto(String chatId, String photoUrl, String caption) {
        if (!hasToken() || !StringUtils.hasText(chatId) || !StringUtils.hasText(photoUrl)) {
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", chatId);
        body.put("photo", photoUrl);
        if (StringUtils.hasText(caption)) {
            body.put("caption", caption);
        }
        postJson("sendPhoto", body);
    }

    @Override
    public void sendMediaGroup(String chatId, List<String> photoUrls) {
        if (!hasToken() || !StringUtils.hasText(chatId) || photoUrls == null || photoUrls.isEmpty()) {
            return;
        }
        if (photoUrls.size() == 1) {
            sendPhoto(chatId, photoUrls.getFirst(), null);
            return;
        }
        List<Map<String, Object>> media = new ArrayList<>();
        for (int i = 0; i < photoUrls.size(); i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", "photo");
            item.put("media", photoUrls.get(i));
            item.put("caption", "Image " + (i + 1));
            media.add(item);
        }
        postJson("sendMediaGroup", Map.of(
                "chat_id", chatId,
                "media", media
        ));
    }

    @Override
    public void answerCallbackQuery(String callbackQueryId, String text) {
        if (!hasToken() || !StringUtils.hasText(callbackQueryId)) {
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callback_query_id", callbackQueryId);
        if (StringUtils.hasText(text)) {
            body.put("text", text);
        }
        postJson("answerCallbackQuery", body);
    }

    @Override
    public void clearInlineKeyboard(String chatId, long messageId) {
        if (!hasToken() || !StringUtils.hasText(chatId) || messageId <= 0) {
            return;
        }
        postJson("editMessageReplyMarkup", Map.of(
                "chat_id", chatId,
                "message_id", messageId,
                "reply_markup", Map.of("inline_keyboard", List.of())
        ));
    }

    @Override
    public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) {
        if (!hasToken()) {
            return List.of();
        }
        try {
            GetUpdatesResponse response = restClient.get()
                    .uri("/bot{token}/getUpdates?offset={offset}&timeout={timeout}",
                            props.telegram().botToken().trim(),
                            offset,
                            Math.max(0, timeoutSeconds))
                    .retrieve()
                    .body(GetUpdatesResponse.class);
            if (response == null || !response.ok() || response.result() == null) {
                return List.of();
            }
            return response.result();
        } catch (RestClientException ex) {
            log.warn("Telegram getUpdates failed: {}", sanitizeMessage(ex.getMessage()));
            return List.of();
        }
    }

    private void postJson(String method, Map<String, Object> payload) {
        try {
            restClient.post()
                    .uri("/bot{token}/" + method, props.telegram().botToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            log.warn("Telegram {} failed: {}", method, sanitizeMessage(ex.getMessage()));
        }
    }

    private String sanitizeMessage(String message) {
        if (!StringUtils.hasText(message) || !hasToken()) {
            return message;
        }
        return message.replace(props.telegram().botToken().trim(), "[REDACTED]");
    }

    private boolean hasToken() {
        return props.telegram() != null && StringUtils.hasText(props.telegram().botToken());
    }
}
