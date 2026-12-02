package com.manypost.telegram.service;

import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.entity.VideoEntity;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class Notifier {

    private static final Logger log = LoggerFactory.getLogger(Notifier.class);

    private final TelegramGateway telegram;
    private final Map<String, Instant> recentAlertTimestamps = new ConcurrentHashMap<>();

    public Notifier(TelegramGateway telegram) {
        this.telegram = telegram;
    }

    public void sendAlert(String message) {
        if (!telegram.isConfigured() || !StringUtils.hasText(message)) {
            return;
        }
        try {
            telegram.sendMessage(telegram.ownerChatId(), message);
        } catch (Exception ex) {
            log.warn("Failed sending Telegram alert: {}", ex.getMessage());
        }
    }

    public void sendThrottledAlert(String dedupeKey, String message, Duration cooldown) {
        if (!telegram.isConfigured() || !StringUtils.hasText(message) || !StringUtils.hasText(dedupeKey)) {
            return;
        }
        Instant now = Instant.now();
        Instant last = recentAlertTimestamps.get(dedupeKey);
        if (last != null && Duration.between(last, now).compareTo(cooldown) < 0) {
            return;
        }
        recentAlertTimestamps.put(dedupeKey, now);
        sendAlert(message);
    }

    public void sendReminderWithControls(String message, boolean autoPublish) {
        if (!telegram.isConfigured() || !StringUtils.hasText(message)) {
            return;
        }
        List<List<InlineButton>> buttons = List.of(List.of(
                new InlineButton("Post Now", "sched:postnow"),
                new InlineButton(
                        autoPublish ? "Auto Post: ON (Turn OFF)" : "Auto Post: OFF (Turn ON)",
                        autoPublish ? "sched:autopost:off" : "sched:autopost:on"
                )
        ));
        try {
            telegram.sendMessageWithKeyboard(telegram.ownerChatId(), message, buttons);
        } catch (Exception ex) {
            log.warn("Failed sending Telegram reminder with controls: {}", ex.getMessage());
        }
    }

    public void sendDraftForApproval(VideoEntity video) {
        if (!telegram.isConfigured() || video == null) {
            return;
        }
        String chatId = telegram.ownerChatId();
        List<CandidateImage> candidates = video.getCandidateImages() == null ? List.of() : video.getCandidateImages();
        List<String> photoUrls = candidates.stream()
                .map(CandidateImage::imageUrl)
                .filter(StringUtils::hasText)
                .limit(3)
                .toList();
        if (photoUrls.isEmpty() && StringUtils.hasText(video.getImageUrl())) {
            photoUrls = List.of(video.getImageUrl());
        }

        if (!photoUrls.isEmpty()) {
            telegram.sendMediaGroup(chatId, photoUrls);
        }

        String summary = formatDraftSummary(video, candidates);
        List<List<InlineButton>> buttons = buildDraftButtons(video, candidates.size());
        telegram.sendMessageWithKeyboard(chatId, summary, buttons);
    }

    private String formatDraftSummary(VideoEntity video, List<CandidateImage> candidates) {
        StringBuilder sb = new StringBuilder();
        sb.append("New draft ready");
        if (video.isNeedsReview()) {
            sb.append(" [Needs Review]");
        }
        sb.append("\nProduct: ").append(nonBlank(video.getProductName(), "Pending"));
        sb.append("\nCategory: ").append(nonBlank(video.getCategory(), "-"));
        sb.append("\nGender: ").append(nonBlank(video.getGender(), "-"));
        sb.append("\nSelected image: ").append(video.getImageSecond() != null ? video.getImageSecond() + "s" : "-");
        if (!candidates.isEmpty()) {
            sb.append(" (").append(candidates.size()).append(" options)");
        }
        sb.append("\nLink: ").append(nonBlank(video.getAffiliateLink(), "-"));
        if (StringUtils.hasText(video.getDescription())) {
            sb.append("\nDescription: ").append(clip(video.getDescription(), 300));
        }
        if (StringUtils.hasText(video.getIgCaption())) {
            sb.append("\n\nInstagram Caption:\n").append(clip(video.getIgCaption(), 650));
        }
        if (StringUtils.hasText(video.getFbCaption())) {
            sb.append("\n\nFacebook Caption:\n").append(clip(video.getFbCaption(), 650));
        }
        if (StringUtils.hasText(video.getYtTitle()) || StringUtils.hasText(video.getYtDescription())) {
            if (StringUtils.hasText(video.getYtTitle())) {
                sb.append("\n\nYouTube Title: ").append(clip(video.getYtTitle(), 120));
            }
            if (StringUtils.hasText(video.getYtDescription())) {
                sb.append("\nYouTube Description:\n").append(clip(video.getYtDescription(), 650));
            }
        }
        sb.append("\n\nID: ").append(video.getId());
        return sb.toString();
    }

    private String clip(String value, int maxLen) {
        String trimmed = value.trim();
        if (trimmed.length() <= maxLen) {
            return trimmed;
        }
        return trimmed.substring(0, Math.max(0, maxLen - 3)) + "...";
    }

    private List<List<InlineButton>> buildDraftButtons(VideoEntity video, int candidateCount) {
        String id = video.getId().toString();
        List<List<InlineButton>> rows = new ArrayList<>();

        List<InlineButton> imageRow = new ArrayList<>();
        int count = Math.min(3, candidateCount);
        for (int i = 1; i <= count; i++) {
            imageRow.add(new InlineButton("Use image " + i, "draft:img:" + i + ":" + id));
        }
        if (!imageRow.isEmpty()) {
            rows.add(imageRow);
        }

        rows.add(List.of(
                new InlineButton("Approve", "draft:approve:" + id),
                new InlineButton("Reject", "draft:reject:" + id)
        ));
        return rows;
    }

    private String nonBlank(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }
}
