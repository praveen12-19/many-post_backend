package com.manypost.telegram.client;

import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import java.util.List;

public interface TelegramGateway {

    boolean isConfigured();

    String ownerChatId();

    void sendMessage(String chatId, String text);

    void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows);

    void sendPhoto(String chatId, String photoUrl, String caption);

    void sendMediaGroup(String chatId, List<String> photoUrls);

    void answerCallbackQuery(String callbackQueryId, String text);

    void clearInlineKeyboard(String chatId, long messageId);

    List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds);
}
