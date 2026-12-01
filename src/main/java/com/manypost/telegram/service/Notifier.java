package com.manypost.telegram.service;

import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.video.dto.CandidateImage;
import com.manypost.video.entity.VideoEntity;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class Notifier {

    private final TelegramGateway telegram;

    public Notifier(TelegramGateway telegram) {
        this.telegram = telegram;
    }

    public void sendAlert(String message) {
        if (!telegram.isConfigured() || !StringUtils.hasText(message)) {
            return;
        }
        telegram.sendMessage(telegram.ownerChatId(), message);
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
            String desc = video.getDescription().trim();
            if (desc.length() > 300) {
                desc = desc.substring(0, 297) + "...";
            }
            sb.append("\nDescription: ").append(desc);
        }
        sb.append("\nID: ").append(video.getId());
        return sb.toString();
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
