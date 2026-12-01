package com.manypost.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.springframework.util.StringUtils;

final class AiJsonExtractor {

    private AiJsonExtractor() {}

    static String encodeImageBase64(Path imagePath) {
        try {
            byte[] bytes = Files.readAllBytes(imagePath);
            return Base64.getEncoder().encodeToString(bytes);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read frame image for AI request: " + imagePath, ex);
        }
    }

    static String extractAndValidateJson(String rawText, ObjectMapper objectMapper, String providerName) {
        if (!StringUtils.hasText(rawText)) {
            throw new IllegalStateException("Empty JSON content from " + providerName);
        }
        String cleaned = rawText.trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "").trim();
        }
        try {
            objectMapper.readTree(cleaned);
            return cleaned;
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid JSON payload returned by " + providerName, ex);
        }
    }
}
