package com.manypost.website;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.manypost.common.config.AppProperties;
import com.manypost.posting.port.WebsiteSyncHook;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Primary
@Service
public class NexoraWebsiteSyncService implements WebsiteSyncHook {

    private static final Logger log = LoggerFactory.getLogger(NexoraWebsiteSyncService.class);

    private final AppProperties props;
    private final VideoRepository videoRepository;
    private final RestClient restClient;
    private final Notifier notifier;

    @Autowired
    public NexoraWebsiteSyncService(
            AppProperties props,
            VideoRepository videoRepository,
            RestClient.Builder restClientBuilder,
            Notifier notifier
    ) {
        this(props, videoRepository, buildClient(restClientBuilder), notifier);
    }

    NexoraWebsiteSyncService(
            AppProperties props,
            VideoRepository videoRepository,
            RestClient restClient
    ) {
        this(props, videoRepository, restClient, null);
    }

    NexoraWebsiteSyncService(
            AppProperties props,
            VideoRepository videoRepository,
            RestClient restClient,
            Notifier notifier
    ) {
        this.props = props;
        this.videoRepository = videoRepository;
        this.restClient = restClient;
        this.notifier = notifier;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return builder.requestFactory(factory).build();
    }

    @Override
    public void syncBeforePublish(VideoEntity video) {
        AppProperties.Nexora nexora = props.nexora();
        if (nexora == null || !nexora.syncEnabled()) {
            return;
        }
        if (StringUtils.hasText(video.getWebsiteProductUrl())) {
            return;
        }
        if (!StringUtils.hasText(nexora.apiUrl()) || !StringUtils.hasText(nexora.apiKey())) {
            log.warn("NEXORA_SYNC_ENABLED=true but NEXORA_API_URL or NEXORA_API_KEY is missing; skipping website sync");
            return;
        }

        String baseUrl = nexora.apiUrl().trim().replaceAll("/+$", "");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", StringUtils.hasText(video.getProductName()) ? video.getProductName().trim() : "Featured Product");
        body.put("category", StringUtils.hasText(video.getCategory()) ? video.getCategory().trim() : "Fashion");
        body.put("gender", StringUtils.hasText(video.getGender()) ? video.getGender().trim() : "Unisex");
        body.put("description", StringUtils.hasText(video.getDescription()) ? video.getDescription().trim() : "");
        body.put("affiliateLink", video.getAffiliateLink());
        body.put("imageUrl", video.getImageUrl());
        body.put("sourceVideoId", video.getId().toString());

        try {
            NexoraProductResponse created = restClient.post()
                    .uri(URI.create(baseUrl + "/api/products"))
                    .header("X-API-Key", nexora.apiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(NexoraProductResponse.class);

            if (created != null && StringUtils.hasText(created.url())) {
                video.setWebsiteProductId(created.id());
                video.setWebsiteProductUrl(created.url().trim());
                videoRepository.save(video);
            }
        } catch (Exception ex) {
            // Website sync failure falls back to affiliateLink in captions rather than blocking social posts.
            log.warn("Nexora website sync failed for video {}: {}", video.getId(), ex.getClass().getSimpleName());
            if (notifier != null) {
                String label = StringUtils.hasText(video.getProductName())
                        ? video.getProductName().trim()
                        : video.getId().toString();
                notifier.sendAlert("Nexora website sync failed for \"" + label + "\": "
                        + ex.getClass().getSimpleName() + ". Using affiliate link fallback.");
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NexoraProductResponse(String id, String slug, String url) {}
}
