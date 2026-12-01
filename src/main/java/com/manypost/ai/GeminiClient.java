package com.manypost.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.common.config.AppProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class GeminiClient implements AiClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiClient.class);
    private static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";
    private static final String FALLBACK_MODEL = "gemini-2.5-flash";
    private static final int MAX_ATTEMPTS = 3;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final AppProperties props;
    private final BackoffSleeper sleeper;

    @Autowired
    public GeminiClient(RestClient.Builder restClientBuilder, ObjectMapper objectMapper, AppProperties props) {
        this(buildDefaultClient(restClientBuilder), objectMapper, props, Thread::sleep);
    }

    GeminiClient(RestClient restClient, ObjectMapper objectMapper, AppProperties props, BackoffSleeper sleeper) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.props = props;
        this.sleeper = sleeper;
    }

    private static RestClient buildDefaultClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(45));
        return builder
                .baseUrl(DEFAULT_BASE_URL)
                .requestFactory(factory)
                .build();
    }

    @Override
    public String generateJson(String prompt, List<Path> imagePaths) {
        AppProperties.Ai ai = props.ai();
        String apiKey = ai != null ? ai.apiKey() : null;
        String primaryModel = ai != null && StringUtils.hasText(ai.model()) ? ai.model().trim() : "gemini-3.8-flash";
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException("GEMINI_API_KEY is not configured");
        }

        Map<String, Object> body = buildRequestBody(prompt, imagePaths);
        try {
            return callWithRetries(primaryModel, apiKey.trim(), body);
        } catch (IllegalStateException primaryFailure) {
            if (!FALLBACK_MODEL.equalsIgnoreCase(primaryModel)) {
                log.warn("Primary Gemini model {} unavailable ({}); retrying with fallback {}",
                        primaryModel, primaryFailure.getMessage(), FALLBACK_MODEL);
                return callWithRetries(FALLBACK_MODEL, apiKey.trim(), body);
            }
            throw primaryFailure;
        }
    }

    private String callWithRetries(String model, String apiKey, Map<String, Object> body) {
        long delayMs = 1000L;

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                String raw = restClient.post()
                        .uri(uriBuilder -> uriBuilder
                                .path("/v1beta/models/{model}:generateContent")
                                .queryParam("key", apiKey)
                                .build(model))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(String.class);

                return extractJsonText(raw);
            } catch (RestClientResponseException ex) {
                int code = ex.getStatusCode().value();
                String reason = summarizeErrorBody(ex.getResponseBodyAsString());
                boolean retryable = code == 429 || code >= 500;
                if (!retryable || attempt == MAX_ATTEMPTS) {
                    throw new IllegalStateException("Gemini API call failed on " + model + " with HTTP " + code
                            + (reason.isEmpty() ? "" : ": " + reason), ex);
                }
                log.warn("Gemini API ({}) returned {} on attempt {}/{}; retrying in {}ms",
                        model, code, attempt, MAX_ATTEMPTS, delayMs);
                sleepQuietly(delayMs);
                delayMs *= 2;
            } catch (Exception ex) {
                if (attempt == MAX_ATTEMPTS) {
                    throw new IllegalStateException("Gemini API call failed on " + model + " after " + MAX_ATTEMPTS + " attempts", ex);
                }
                log.warn("Gemini API ({}) error on attempt {}/{}: {}; retrying in {}ms",
                        model, attempt, MAX_ATTEMPTS, ex.getMessage(), delayMs);
                sleepQuietly(delayMs);
                delayMs *= 2;
            }
        }
        throw new IllegalStateException("Gemini API call exhausted retries");
    }

    private String summarizeErrorBody(String body) {
        if (!StringUtils.hasText(body)) {
            return "";
        }
        String singleLine = body.replaceAll("\\s+", " ").trim();
        return singleLine.length() > 200 ? singleLine.substring(0, 200) : singleLine;
    }

    private Map<String, Object> buildRequestBody(String prompt, List<Path> imagePaths) {
        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("text", prompt));

        if (imagePaths != null) {
            for (Path imagePath : imagePaths) {
                try {
                    byte[] bytes = Files.readAllBytes(imagePath);
                    parts.add(Map.of("inlineData", Map.of(
                            "mimeType", "image/jpeg",
                            "data", Base64.getEncoder().encodeToString(bytes)
                    )));
                } catch (IOException ex) {
                    throw new IllegalStateException("Failed to read frame image for Gemini: " + imagePath, ex);
                }
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("contents", List.of(Map.of("parts", parts)));
        body.put("generationConfig", Map.of("responseMimeType", "application/json"));
        return body;
    }

    private String extractJsonText(String rawResponse) {
        if (!StringUtils.hasText(rawResponse)) {
            throw new IllegalStateException("Empty response from Gemini API");
        }
        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            String text = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
            if (!StringUtils.hasText(text)) {
                throw new IllegalStateException("Missing candidate text in Gemini response");
            }
            String cleaned = text.trim();
            if (cleaned.startsWith("```")) {
                cleaned = cleaned.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "").trim();
            }
            objectMapper.readTree(cleaned);
            return cleaned;
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid JSON payload returned by Gemini", ex);
        }
    }

    private void sleepQuietly(long millis) {
        try {
            sleeper.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during Gemini retry backoff", ex);
        }
    }

    @FunctionalInterface
    interface BackoffSleeper {
        void sleep(long millis) throws InterruptedException;
    }
}
