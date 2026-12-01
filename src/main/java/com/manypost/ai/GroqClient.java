package com.manypost.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.common.config.AppProperties;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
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
public class GroqClient implements AiClient {

    private static final String DEFAULT_BASE_URL = "https://api.groq.com/openai/v1";
    private static final String DEFAULT_TEXT_MODEL = "openai/gpt-oss-120b";
    private static final String DEFAULT_VISION_MODEL = "qwen/qwen3.8-27b";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final AppProperties props;

    @Autowired
    public GroqClient(RestClient.Builder restClientBuilder, ObjectMapper objectMapper, AppProperties props) {
        this(buildDefaultClient(restClientBuilder), objectMapper, props);
    }

    GroqClient(RestClient restClient, ObjectMapper objectMapper, AppProperties props) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.props = props;
    }

    private static RestClient buildDefaultClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(45));
        return builder.requestFactory(factory).build();
    }

    public boolean isConfigured() {
        return props.ai() != null
                && props.ai().groq() != null
                && StringUtils.hasText(props.ai().groq().apiKey());
    }

    @Override
    public String generateJson(String prompt, List<Path> imagePaths) {
        if (!isConfigured()) {
            throw new IllegalStateException("GROQ_API_KEY is not configured");
        }
        AppProperties.Ai.Groq groq = props.ai().groq();
        boolean hasImages = imagePaths != null && !imagePaths.isEmpty();

        String baseUrl = StringUtils.hasText(groq.baseUrl()) ? groq.baseUrl().trim().replaceAll("/+$", "") : DEFAULT_BASE_URL;
        String model = hasImages
                ? (StringUtils.hasText(groq.visionModel()) ? groq.visionModel().trim() : DEFAULT_VISION_MODEL)
                : (StringUtils.hasText(groq.model()) ? groq.model().trim() : DEFAULT_TEXT_MODEL);

        Object messageContent;
        if (hasImages) {
            List<Map<String, Object>> parts = new ArrayList<>();
            parts.add(Map.of("type", "text", "text", prompt));
            for (Path imagePath : imagePaths.stream().limit(3).toList()) {
                String base64 = AiJsonExtractor.encodeImageBase64(imagePath);
                parts.add(Map.of(
                        "type", "image_url",
                        "image_url", Map.of("url", "data:image/jpeg;base64," + base64)
                ));
            }
            messageContent = parts;
        } else {
            messageContent = prompt;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", messageContent)));
        body.put("response_format", Map.of("type", "json_object"));

        try {
            String raw = restClient.post()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .header("Authorization", "Bearer " + groq.apiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(raw);
            String text = root.path("choices").path(0).path("message").path("content").asText("");
            return AiJsonExtractor.extractAndValidateJson(text, objectMapper, "Groq");
        } catch (RestClientResponseException ex) {
            String errBody = ex.getResponseBodyAsString();
            String summary = errBody == null ? "" : errBody.replaceAll("\\s+", " ").trim();
            if (summary.length() > 200) {
                summary = summary.substring(0, 200);
            }
            throw new IllegalStateException("Groq API call failed on " + model + " with HTTP "
                    + ex.getStatusCode().value() + (summary.isEmpty() ? "" : ": " + summary), ex);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Groq API call failed", ex);
        }
    }
}
