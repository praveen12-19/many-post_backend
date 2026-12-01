package com.manypost.telegram.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public final class TelegramDtos {

    private TelegramDtos() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GetUpdatesResponse(
            boolean ok,
            List<TelegramUpdate> result
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TelegramUpdate(
            @JsonProperty("update_id") long updateId,
            TelegramMessage message,
            @JsonProperty("callback_query") TelegramCallbackQuery callbackQuery
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TelegramMessage(
            @JsonProperty("message_id") long messageId,
            TelegramChat chat,
            String text
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TelegramChat(
            long id,
            String type
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TelegramCallbackQuery(
            String id,
            TelegramUser from,
            TelegramMessage message,
            String data
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TelegramUser(
            long id
    ) {}

    public record InlineButton(
            String text,
            String callbackData
    ) {}
}
