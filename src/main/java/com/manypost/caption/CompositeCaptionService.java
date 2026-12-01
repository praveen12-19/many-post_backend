package com.manypost.caption;

import com.manypost.common.domain.Platform;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Primary
@Service
public class CompositeCaptionService implements CaptionService {

    private static final Logger log = LoggerFactory.getLogger(CompositeCaptionService.class);

    private final GeminiCaptionService geminiCaptionService;
    private final TemplateCaptionService templateCaptionService;
    private final Notifier notifier;

    public CompositeCaptionService(
            GeminiCaptionService geminiCaptionService,
            TemplateCaptionService templateCaptionService
    ) {
        this(geminiCaptionService, templateCaptionService, null);
    }

    @Autowired
    public CompositeCaptionService(
            GeminiCaptionService geminiCaptionService,
            TemplateCaptionService templateCaptionService,
            Notifier notifier
    ) {
        this.geminiCaptionService = geminiCaptionService;
        this.templateCaptionService = templateCaptionService;
        this.notifier = notifier;
    }

    @Override
    public GeneratedCaption generate(VideoEntity video, Platform platform, SettingsEntity settings) {
        try {
            return geminiCaptionService.generate(video, platform, settings);
        } catch (Exception ex) {
            log.warn("Gemini caption generation failed for {} ({}); falling back to template: {}",
                    video.getId(), platform, ex.getMessage());
            if (notifier != null) {
                String label = StringUtils.hasText(video.getProductName())
                        ? video.getProductName().trim()
                        : (video.getStorageKey() != null ? video.getStorageKey() : String.valueOf(video.getId()));
                notifier.sendAlert("AI caption generation failed for \"" + label + "\" (" + platform.name()
                        + "): " + truncate(ex.getMessage(), 150) + ". Used template fallback.");
            }
            return templateCaptionService.generate(video, platform, settings);
        }
    }

    private String truncate(String msg, int maxLen) {
        if (!StringUtils.hasText(msg)) {
            return "Unknown error";
        }
        String trimmed = msg.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen) + "...";
    }
}
