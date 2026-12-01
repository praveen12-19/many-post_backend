package com.manypost.caption;

import com.manypost.common.domain.Platform;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.video.entity.VideoEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

@Primary
@Service
public class CompositeCaptionService implements CaptionService {

    private static final Logger log = LoggerFactory.getLogger(CompositeCaptionService.class);

    private final GeminiCaptionService geminiCaptionService;
    private final TemplateCaptionService templateCaptionService;

    public CompositeCaptionService(
            GeminiCaptionService geminiCaptionService,
            TemplateCaptionService templateCaptionService
    ) {
        this.geminiCaptionService = geminiCaptionService;
        this.templateCaptionService = templateCaptionService;
    }

    @Override
    public GeneratedCaption generate(VideoEntity video, Platform platform, SettingsEntity settings) {
        try {
            return geminiCaptionService.generate(video, platform, settings);
        } catch (Exception ex) {
            log.warn("Gemini caption generation failed for {} ({}); falling back to template: {}",
                    video.getId(), platform, ex.getMessage());
            return templateCaptionService.generate(video, platform, settings);
        }
    }
}
