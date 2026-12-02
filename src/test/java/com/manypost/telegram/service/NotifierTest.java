package com.manypost.telegram.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.entity.VideoEntity;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotifierTest {

    @Test
    void sendDraftForApproval_sendsCandidatePhotosAndInlineKeyboard() {
        RecordingGateway gateway = new RecordingGateway(true, "999111");
        Notifier notifier = new Notifier(gateway);

        UUID id = UUID.randomUUID();
        VideoEntity video = new VideoEntity();
        video.setId(id);
        video.setProductName("Cotton Kurti");
        video.setCategory("Kurtis");
        video.setGender("Women");
        video.setImageSecond(BigDecimal.valueOf(2.0));
        video.setAffiliateLink("https://meesho.com/kurti");
        video.setNeedsReview(false);
        video.setIgCaption("IG kurti caption @meeshoapp");
        video.setFbCaption("FB kurti caption");
        video.setYtTitle("Cotton Kurti #Shorts");
        video.setYtDescription("YT kurti description");
        video.setCandidateImages(List.of(
                new CandidateImage(1.0, "tmp/1", "https://img/1.jpg"),
                new CandidateImage(2.0, "tmp/2", "https://img/2.jpg"),
                new CandidateImage(3.0, "tmp/3", "https://img/3.jpg")
        ));

        notifier.sendDraftForApproval(video);

        assertEquals(1, gateway.mediaGroups.size());
        assertEquals(List.of("https://img/1.jpg", "https://img/2.jpg", "https://img/3.jpg"), gateway.mediaGroups.getFirst());
        assertEquals(1, gateway.keyboards.size());
        String summaryText = gateway.keyboardTexts.getFirst();
        assertTrue(summaryText.contains("Cotton Kurti"));
        assertTrue(summaryText.contains("Instagram Caption:"));
        assertTrue(summaryText.contains("IG kurti caption @meeshoapp"));
        assertTrue(summaryText.contains("Facebook Caption:"));
        assertTrue(summaryText.contains("FB kurti caption"));
        assertTrue(summaryText.contains("YouTube Title: Cotton Kurti #Shorts"));
        assertTrue(summaryText.contains("YT kurti description"));
        List<List<InlineButton>> rows = gateway.keyboards.getFirst();
        assertEquals(2, rows.size());
        assertEquals(3, rows.get(0).size());
        assertEquals("draft:img:2:" + id, rows.get(0).get(1).callbackData());
        assertEquals("draft:approve:" + id, rows.get(1).get(0).callbackData());
        assertEquals("draft:reject:" + id, rows.get(1).get(1).callbackData());
    }

    @Test
    void sendAlert_doesNothingWhenUnconfigured() {
        RecordingGateway gateway = new RecordingGateway(false, null);
        Notifier notifier = new Notifier(gateway);

        notifier.sendAlert("hello");
        assertTrue(gateway.messages.isEmpty());
    }

    public static class RecordingGateway implements TelegramGateway {
        public final boolean configured;
        public final String ownerId;
        public final List<String> messages = new ArrayList<>();
        public final List<List<String>> mediaGroups = new ArrayList<>();
        public final List<String> keyboardTexts = new ArrayList<>();
        public final List<List<List<InlineButton>>> keyboards = new ArrayList<>();
        public final List<String> callbackAnswers = new ArrayList<>();
        public final List<Long> clearedMessageIds = new ArrayList<>();

        public RecordingGateway(boolean configured, String ownerId) {
            this.configured = configured;
            this.ownerId = ownerId;
        }

        @Override public boolean isConfigured() { return configured; }
        @Override public String ownerChatId() { return ownerId; }
        @Override public void sendMessage(String chatId, String text) { messages.add(text); }
        @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {
            keyboardTexts.add(text);
            keyboards.add(rows);
        }
        @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
        @Override public void sendMediaGroup(String chatId, List<String> photoUrls) { mediaGroups.add(photoUrls); }
        @Override public void answerCallbackQuery(String callbackQueryId, String text) { callbackAnswers.add(text); }
        @Override public void clearInlineKeyboard(String chatId, long messageId) { clearedMessageIds.add(messageId); }
        @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
    }
}
