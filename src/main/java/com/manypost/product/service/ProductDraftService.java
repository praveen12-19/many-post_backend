package com.manypost.product.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.AiClient;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.caption.CaptionService;
import com.manypost.caption.GeneratedCaption;
import com.manypost.common.domain.Platform;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import java.nio.file.Path;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class ProductDraftService {

    private static final Logger log = LoggerFactory.getLogger(ProductDraftService.class);

    private final AiClient aiClient;
    private final PromptTemplateLoader promptLoader;
    private final ObjectMapper objectMapper;
    private final CaptionService captionService;
    private final Notifier notifier;

    public ProductDraftService(
            AiClient aiClient,
            PromptTemplateLoader promptLoader,
            ObjectMapper objectMapper
    ) {
        this(aiClient, promptLoader, objectMapper, null, null);
    }

    public ProductDraftService(
            AiClient aiClient,
            PromptTemplateLoader promptLoader,
            ObjectMapper objectMapper,
            CaptionService captionService
    ) {
        this(aiClient, promptLoader, objectMapper, captionService, null);
    }

    @Autowired
    public ProductDraftService(
            AiClient aiClient,
            PromptTemplateLoader promptLoader,
            ObjectMapper objectMapper,
            CaptionService captionService,
            Notifier notifier
    ) {
        this.aiClient = aiClient;
        this.promptLoader = promptLoader;
        this.objectMapper = objectMapper;
        this.captionService = captionService;
        this.notifier = notifier;
    }

    public void generateDraft(VideoEntity video, List<Path> contextFrames, SettingsEntity settings) {
        List<String> allowedCategories = settings.getCategories() != null ? settings.getCategories() : List.of();
        List<String> allowedGenders = settings.getGenders() != null ? settings.getGenders() : List.of();

        String prompt = promptLoader.getTemplate("product-details.txt")
                .replace("{{CATEGORIES}}", allowedCategories.isEmpty() ? "(none configured)" : String.join(", ", allowedCategories))
                .replace("{{GENDERS}}", allowedGenders.isEmpty() ? "(none configured)" : String.join(", ", allowedGenders))
                .replace("{{OWNER_NOTE}}", StringUtils.hasText(video.getNote()) ? video.getNote().trim() : "(none)");

        boolean needsReview = false;
        try {
            String json = aiClient.generateJson(prompt, contextFrames);
            JsonNode root = objectMapper.readTree(json);

            String productName = cleanText(root.path("productName").asText(""));
            String rawCategory = cleanText(root.path("category").asText(""));
            String rawGender = cleanText(root.path("gender").asText(""));
            String description = cleanText(root.path("description").asText(""));

            if (!StringUtils.hasText(productName)) {
                productName = null;
                needsReview = true;
            }

            String validCategory = matchAllowed(rawCategory, allowedCategories);
            if (validCategory == null && !allowedCategories.isEmpty()) {
                needsReview = true;
            } else if (validCategory == null && StringUtils.hasText(rawCategory) && allowedCategories.isEmpty()) {
                // Keep empty and flag review when categories are not yet configured.
                needsReview = true;
            }

            String validGender = matchAllowed(rawGender, allowedGenders);
            if (validGender == null) {
                needsReview = true;
            }

            if (!StringUtils.hasText(description)) {
                description = null;
                needsReview = true;
            }

            video.setProductName(productName);
            video.setCategory(validCategory);
            video.setGender(validGender);
            video.setDescription(description);
            video.setNeedsReview(needsReview);

            if (StringUtils.hasText(productName) || StringUtils.hasText(description)) {
                generateCaptions(video, settings);
            }
        } catch (Exception ex) {
            log.warn("AI product draft generation failed for video {}: {}", video.getId(), ex.getMessage());
            video.setNeedsReview(true);
            if (notifier != null) {
                String label = StringUtils.hasText(video.getStorageKey())
                        ? video.getStorageKey()
                        : String.valueOf(video.getId());
                notifier.sendAlert("AI product draft failed for \"" + label + "\": "
                        + truncate(ex.getMessage(), 150) + ". Marked for manual review.");
            }
        }
    }

    public void generateCaptions(VideoEntity video, SettingsEntity settings) {
        if (captionService == null) {
            return;
        }
        String label = StringUtils.hasText(video.getProductName())
                ? video.getProductName().trim()
                : (StringUtils.hasText(video.getStorageKey()) ? video.getStorageKey() : String.valueOf(video.getId()));
        try {
            GeneratedCaption ig = captionService.generate(video, Platform.INSTAGRAM, settings);
            video.setIgCaption(ig != null ? trimOrNull(ig.body()) : null);
        } catch (Exception ex) {
            log.warn("Draft Instagram caption generation failed for video {}: {}", video.getId(), ex.getMessage());
            if (notifier != null) {
                notifier.sendAlert("AI caption generation failed for \"" + label + "\" (INSTAGRAM): "
                        + truncate(ex.getMessage(), 150));
            }
        }
        try {
            GeneratedCaption fb = captionService.generate(video, Platform.FACEBOOK, settings);
            video.setFbCaption(fb != null ? trimOrNull(fb.body()) : null);
        } catch (Exception ex) {
            log.warn("Draft Facebook caption generation failed for video {}: {}", video.getId(), ex.getMessage());
            if (notifier != null) {
                notifier.sendAlert("AI caption generation failed for \"" + label + "\" (FACEBOOK): "
                        + truncate(ex.getMessage(), 150));
            }
        }
        try {
            GeneratedCaption yt = captionService.generate(video, Platform.YOUTUBE, settings);
            if (yt != null) {
                video.setYtTitle(trimOrNull(yt.title()));
                video.setYtDescription(trimOrNull(yt.body()));
                video.setYtTags(yt.tags());
            }
        } catch (Exception ex) {
            log.warn("Draft YouTube caption generation failed for video {}: {}", video.getId(), ex.getMessage());
            if (notifier != null) {
                notifier.sendAlert("AI caption generation failed for \"" + label + "\" (YOUTUBE): "
                        + truncate(ex.getMessage(), 150));
            }
        }
    }

    private String truncate(String msg, int maxLen) {
        if (!StringUtils.hasText(msg)) {
            return "Unknown error";
        }
        String trimmed = msg.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen) + "...";
    }

    private String trimOrNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    public boolean computeNeedsReview(VideoEntity video, SettingsEntity settings) {
        if (!StringUtils.hasText(video.getProductName()) || !StringUtils.hasText(video.getDescription())) {
            return true;
        }
        List<String> allowedCategories = settings.getCategories() != null ? settings.getCategories() : List.of();
        if (!allowedCategories.isEmpty() && matchAllowed(video.getCategory(), allowedCategories) == null) {
            return true;
        }
        List<String> allowedGenders = settings.getGenders() != null ? settings.getGenders() : List.of();
        return !allowedGenders.isEmpty() && matchAllowed(video.getGender(), allowedGenders) == null;
    }

    private String matchAllowed(String candidate, List<String> allowed) {
        if (!StringUtils.hasText(candidate) || allowed == null || allowed.isEmpty()) {
            return null;
        }
        String trimmed = candidate.trim();
        for (String item : allowed) {
            if (item != null && item.trim().equalsIgnoreCase(trimmed)) {
                return item.trim();
            }
        }
        return null;
    }

    private String cleanText(String raw) {
        return StringUtils.hasText(raw) ? raw.trim() : "";
    }
}
