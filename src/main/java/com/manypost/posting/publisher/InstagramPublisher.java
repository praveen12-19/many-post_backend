package com.manypost.posting.publisher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.manypost.caption.GeneratedCaption;
import com.manypost.common.domain.Platform;
import com.manypost.platform.service.PlatformTokenService;
import com.manypost.video.entity.VideoEntity;
import java.net.URI;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class InstagramPublisher implements PlatformPublisher {

    private static final Logger log = LoggerFactory.getLogger(InstagramPublisher.class);
    private static final String GRAPH_BASE = "https://graph.facebook.com/v21.0";
    private static final String DEFAULT_REEL_USER_TAGS =
            "[{\"username\":\"meeshoapp\"},{\"username\":\"meeshocreatorclub\"}]";
    private static final int MAX_POLL_ATTEMPTS = 25;
    private static final long POLL_DELAY_MS = 3000L;

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final PlatformTokenService tokenService;
    private final RestClient restClient;
    private final Sleeper sleeper;

    @Autowired
    public InstagramPublisher(PlatformTokenService tokenService, RestClient.Builder restClientBuilder) {
        this(tokenService, buildClient(restClientBuilder), Thread::sleep);
    }

    InstagramPublisher(PlatformTokenService tokenService, RestClient restClient, Sleeper sleeper) {
        this.tokenService = tokenService;
        this.restClient = restClient;
        this.sleeper = sleeper;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(15));
        factory.setReadTimeout(Duration.ofSeconds(45));
        return builder.requestFactory(factory).build();
    }

    @Override
    public Platform platform() {
        return Platform.INSTAGRAM;
    }

    @Override
    public PublishResult publish(VideoEntity video, GeneratedCaption caption) {
        if (!StringUtils.hasText(video.getPublicUrl())) {
            throw new IllegalStateException("Public video URL is required to publish Instagram Reel");
        }
        String igUserId = tokenService.getMetaIgUserId();
        String accessToken = tokenService.getMetaUserToken();
        String captionText = caption != null && StringUtils.hasText(caption.body()) ? caption.body() : "";

        try {
            IdResponse container = createReelContainer(igUserId, accessToken, video.getPublicUrl().trim(), captionText, true);
            if (container == null || !StringUtils.hasText(container.id())) {
                throw new IllegalStateException("Instagram container creation returned empty id");
            }

            waitForContainerFinished(container.id(), accessToken);

            MultiValueMap<String, String> publishForm = new LinkedMultiValueMap<>();
            publishForm.add("creation_id", container.id());
            publishForm.add("access_token", accessToken);

            IdResponse published = restClient.post()
                    .uri(GRAPH_BASE + "/" + igUserId + "/media_publish")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(publishForm)
                    .retrieve()
                    .body(IdResponse.class);
            if (published == null || !StringUtils.hasText(published.id())) {
                throw new IllegalStateException("Instagram media publish returned empty id");
            }

            String permalink = fetchPermalink(published.id(), accessToken);
            return new PublishResult(published.id(), permalink);
        } catch (RestClientResponseException ex) {
            throw new IllegalStateException("Instagram Graph API error HTTP " + ex.getStatusCode().value()
                    + ": " + ex.getResponseBodyAsString(), ex);
        }
    }

    private IdResponse createReelContainer(
            String igUserId,
            String accessToken,
            String videoUrl,
            String captionText,
            boolean includeUserTags) {
        MultiValueMap<String, String> createForm = new LinkedMultiValueMap<>();
        createForm.add("media_type", "REELS");
        createForm.add("video_url", videoUrl);
        createForm.add("caption", captionText);
        createForm.add("share_to_feed", "true");
        if (includeUserTags) {
            createForm.add("user_tags", DEFAULT_REEL_USER_TAGS);
        }
        createForm.add("access_token", accessToken);

        try {
            return restClient.post()
                    .uri(GRAPH_BASE + "/" + igUserId + "/media")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(createForm)
                    .retrieve()
                    .body(IdResponse.class);
        } catch (RestClientResponseException ex) {
            if (includeUserTags && ex.getStatusCode().value() == 400) {
                log.warn("Instagram rejected user_tags on Reel container ({}); retrying without user_tags",
                        ex.getResponseBodyAsString());
                return createReelContainer(igUserId, accessToken, videoUrl, captionText, false);
            }
            throw ex;
        }
    }

    private void waitForContainerFinished(String creationId, String accessToken) {
        for (int attempt = 1; attempt <= MAX_POLL_ATTEMPTS; attempt++) {
            ContainerStatusResponse status = restClient.get()
                    .uri(URI.create(GRAPH_BASE + "/" + creationId + "?fields=status_code,status&access_token=" + accessToken))
                    .retrieve()
                    .body(ContainerStatusResponse.class);
            String code = status != null && status.statusCode() != null ? status.statusCode().toUpperCase() : "";
            if ("FINISHED".equals(code) || "PUBLISHED".equals(code)) {
                return;
            }
            if ("ERROR".equals(code) || "EXPIRED".equals(code)) {
                throw new IllegalStateException("Instagram video container failed with status " + code);
            }
            if (attempt < MAX_POLL_ATTEMPTS) {
                try {
                    sleeper.sleep(POLL_DELAY_MS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for Instagram container", ex);
                }
            }
        }
        throw new IllegalStateException("Instagram video container did not finish processing in time");
    }

    private String fetchPermalink(String mediaId, String accessToken) {
        try {
            PermalinkResponse resp = restClient.get()
                    .uri(URI.create(GRAPH_BASE + "/" + mediaId + "?fields=permalink&access_token=" + accessToken))
                    .retrieve()
                    .body(PermalinkResponse.class);
            if (resp != null && StringUtils.hasText(resp.permalink())) {
                return resp.permalink();
            }
        } catch (Exception ignored) {
            // Fall back to standard reel URL if permalink lookup fails.
        }
        return "https://www.instagram.com/reel/" + mediaId + "/";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IdResponse(String id) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContainerStatusResponse(
            @JsonProperty("status_code") String statusCode,
            String status
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PermalinkResponse(String permalink) {}
}
