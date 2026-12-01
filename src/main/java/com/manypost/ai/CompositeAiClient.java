package com.manypost.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

@Primary
@Service
public class CompositeAiClient implements AiClient {

    private static final Logger log = LoggerFactory.getLogger(CompositeAiClient.class);

    private final GeminiClient geminiClient;
    private final GroqClient groqClient;
    private final OllamaClient ollamaClient;

    public CompositeAiClient(
            GeminiClient geminiClient,
            GroqClient groqClient,
            OllamaClient ollamaClient
    ) {
        this.geminiClient = geminiClient;
        this.groqClient = groqClient;
        this.ollamaClient = ollamaClient;
    }

    @Override
    public String generateJson(String prompt, List<Path> imagePaths) {
        List<String> failures = new ArrayList<>();

        if (geminiClient.isConfigured()) {
            try {
                return geminiClient.generateJson(prompt, imagePaths);
            } catch (Exception ex) {
                log.warn("Gemini AI provider failed; trying next configured provider: {}", ex.getMessage());
                failures.add("Gemini: " + ex.getMessage());
            }
        }

        if (groqClient.isConfigured()) {
            try {
                return groqClient.generateJson(prompt, imagePaths);
            } catch (Exception ex) {
                log.warn("Groq AI provider failed; trying next configured provider: {}", ex.getMessage());
                failures.add("Groq: " + ex.getMessage());
            }
        }

        if (ollamaClient.isConfigured()) {
            try {
                return ollamaClient.generateJson(prompt, imagePaths);
            } catch (Exception ex) {
                log.warn("Ollama AI provider failed: {}", ex.getMessage());
                failures.add("Ollama: " + ex.getMessage());
            }
        }

        if (failures.isEmpty()) {
            throw new IllegalStateException("No AI provider is configured (set GEMINI_API_KEY, GROQ_API_KEY, or OLLAMA_ENABLED=true)");
        }
        throw new IllegalStateException("All configured AI providers failed: " + String.join(" | ", failures));
    }
}
