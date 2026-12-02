package com.manypost.ai;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class PromptTemplateLoader {

    private static final String[] TEMPLATE_NAMES = {
            "product-details.txt",
            "caption-instagram.txt",
            "caption-youtube.txt",
            "caption-facebook.txt",
            "low-view-insights.txt"
    };

    private final Map<String, String> templates = new ConcurrentHashMap<>();

    @PostConstruct
    public void loadAll() {
        for (String name : TEMPLATE_NAMES) {
            templates.put(name, readClasspathPrompt(name));
        }
    }

    public String getTemplate(String name) {
        return templates.computeIfAbsent(name, this::readClasspathPrompt);
    }

    private String readClasspathPrompt(String name) {
        ClassPathResource resource = new ClassPathResource("prompts/" + name);
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load prompt template: prompts/" + name, ex);
        }
    }
}
