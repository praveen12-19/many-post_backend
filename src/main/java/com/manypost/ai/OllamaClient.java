package com.manypost.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.common.config.AppProperties;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class OllamaClient implements AiClient {

    private static final String DEFAULT_BASE_URL = "http://localhost:11434";
    private static final String DEFAULT_TEXT_MODEL = "llama3.2";
    private static final String DEFAULT_VISION_MODEL = "llama3.2-vision";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final AppProperties props;

    @Autowired
    public OllamaClient(RestClient.Builder restClientBuilder, ObjectMapper objectMapper, AppProperties props) {
        this(buildDefaultClient(restClientBuilder), objectMapper, props);
    }

    OllamaClient(RestClient restClient, ObjectMapper objectMapper, AppProperties props) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.props = props;
    }

    private static RestClient buildDefaultClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofMinutes(2));
        return builder.requestFactory(factory).build();
    }

    public boolean isConfigured() {
        return props.ai() != null
                && props.ai().ollama() != null
                && props.ai().ollama().enabled()
                && StringUtils.hasText(props.ai().ollama().baseUrl());
    }

    @Override
    public String generateJson(String prompt, List<Path> imagePaths) {
        if (!isConfigured()) {
            throw new IllegalStateException("Ollama is not enabled");
        }
        AppProperties.Ai.Ollama ollama = props.ai().ollama();
        boolean hasImages = imagePaths != null && !imagePaths.isEmpty();

        String baseUrl = ollama.baseUrl().trim().replaceAll("/+$", "");
        String model = hasImages
                ? (StringUtils.hasText(ollama.visionModel()) ? ollama.visionModel().trim() : DEFAULT_VISION_MODEL)
                : (StringUtils.hasText(ollama.model()) ? ollama.model().trim() : DEFAULT_TEXT_MODEL);

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "user");
        message.put("content", prompt);
        if (hasImages) {
            List<String> encodedImages = imagePaths.stream()
                    .limit(5)
                    .map(AiJsonExtractor::encodeImageBase64)
                    .toList();
            message.put("images", encodedImages);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(message));
        body.put("format", "json");
        body.put("stream", false);

        try {
            String raw = restClient.post()
                    .uri(URI.create(baseUrl + "/api/chat"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(raw);
            String text = root.path("message").path("content").asText("");
            return AiJsonExtractor.extractAndValidateJson(text, objectMapper, "Ollama");
        } catch (RestClientResponseException ex) {
            throw new IllegalStateException("Ollama call failed with HTTP " + ex.getStatusCode().value(), ex);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Ollama call failed", ex);
        }
    }
}
