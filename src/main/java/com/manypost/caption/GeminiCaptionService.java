package com.manypost.caption;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.AiClient;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.common.domain.Platform;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.video.entity.VideoEntity;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class GeminiCaptionService implements CaptionService {

    private final AiClient aiClient;
    private final PromptTemplateLoader promptLoader;
    private final ObjectMapper objectMapper;

    public GeminiCaptionService(AiClient aiClient, PromptTemplateLoader promptLoader, ObjectMapper objectMapper) {
        this.aiClient = aiClient;
        this.promptLoader = promptLoader;
        this.objectMapper = objectMapper;
    }

    @Override
    public GeneratedCaption generate(VideoEntity video, Platform platform, SettingsEntity settings) {
        String templateName = switch (platform) {
            case INSTAGRAM -> "caption-instagram.txt";
            case YOUTUBE -> "caption-youtube.txt";
            case FACEBOOK -> "caption-facebook.txt";
        };

        String prompt = promptLoader.getTemplate(templateName)
                .replace("{{PRODUCT_NAME}}", safe(video.getProductName(), "Trending Find"))
                .replace("{{CATEGORY}}", safe(video.getCategory(), "Lifestyle"))
                .replace("{{GENDER}}", safe(video.getGender(), "Unisex"))
                .replace("{{DESCRIPTION}}", safe(video.getDescription(), "Check out this featured product."))
                .replace("{{LANGUAGE}}", safe(settings.getCaptionLanguage(), "en"))
                .replace("{{BRAND_HANDLE}}", CaptionFormatter.normalizeHandle(settings.getBrandHandle()));

        String json = aiClient.generateJson(prompt);
        try {
            JsonNode root = objectMapper.readTree(json);
            return switch (platform) {
                case INSTAGRAM -> {
                    String hook = root.path("hook").asText("");
                    String body = root.path("body").asText("");
                    if (!StringUtils.hasText(hook) && !StringUtils.hasText(body)) {
                        throw new IllegalStateException("Empty Instagram caption from Gemini");
                    }
                    yield CaptionFormatter.formatInstagram(hook, body, readStringArray(root.path("hashtags")), video, settings);
                }
                case YOUTUBE -> {
                    String title = root.path("title").asText("");
                    String desc = root.path("description").asText("");
                    if (!StringUtils.hasText(title) && !StringUtils.hasText(desc)) {
                        throw new IllegalStateException("Empty YouTube caption from Gemini");
                    }
                    yield CaptionFormatter.formatYouTube(
                            title,
                            desc,
                            readStringArray(root.path("tags")),
                            readStringArray(root.path("hashtags")),
                            video,
                            settings
                    );
                }
                case FACEBOOK -> {
                    String caption = root.path("caption").asText("");
                    if (!StringUtils.hasText(caption)) {
                        throw new IllegalStateException("Empty Facebook caption from Gemini");
                    }
                    yield CaptionFormatter.formatFacebook(caption, readStringArray(root.path("hashtags")), video, settings);
                }
            };
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Gemini caption JSON for " + platform, ex);
        }
    }

    private List<String> readStringArray(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isTextual() && StringUtils.hasText(item.asText())) {
                    list.add(item.asText().trim());
                }
            }
        }
        return list;
    }

    private String safe(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }
}
