package com.manypost.posting.publisher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.manypost.caption.GeneratedCaption;
import com.manypost.common.domain.Platform;
import com.manypost.platform.service.PlatformTokenService;
import com.manypost.video.entity.VideoEntity;
import java.net.URI;
import java.time.Duration;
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
public class FacebookPublisher implements PlatformPublisher {

    private static final String GRAPH_BASE = "https://graph.facebook.com/v21.0";

    private final PlatformTokenService tokenService;
    private final RestClient restClient;

    @Autowired
    public FacebookPublisher(PlatformTokenService tokenService, RestClient.Builder restClientBuilder) {
        this(tokenService, buildClient(restClientBuilder));
    }

    FacebookPublisher(PlatformTokenService tokenService, RestClient restClient) {
        this.tokenService = tokenService;
        this.restClient = restClient;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(15));
        factory.setReadTimeout(Duration.ofMinutes(2));
        return builder.requestFactory(factory).build();
    }

    @Override
    public Platform platform() {
        return Platform.FACEBOOK;
    }

    @Override
    public PublishResult publish(VideoEntity video, GeneratedCaption caption) {
        if (!StringUtils.hasText(video.getPublicUrl())) {
            throw new IllegalStateException("Public video URL is required to publish Facebook Reel");
        }
        String pageId = tokenService.getMetaPageId();
        String userToken = tokenService.getMetaUserToken();
        String captionText = caption != null && StringUtils.hasText(caption.body()) ? caption.body() : "";

        try {
            String pageToken = resolvePageToken(pageId, userToken);

            MultiValueMap<String, String> startForm = new LinkedMultiValueMap<>();
            startForm.add("upload_phase", "start");
            startForm.add("access_token", pageToken);

            StartReelResponse started = restClient.post()
                    .uri(GRAPH_BASE + "/" + pageId + "/video_reels")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(startForm)
                    .retrieve()
                    .body(StartReelResponse.class);
            if (started == null || !StringUtils.hasText(started.videoId())) {
                throw new IllegalStateException("Facebook video_reels start phase did not return video_id");
            }

            String uploadUrl = StringUtils.hasText(started.uploadUrl())
                    ? started.uploadUrl()
                    : "https://rupload.facebook.com/video-upload/v21.0/" + started.videoId();

            restClient.post()
                    .uri(URI.create(uploadUrl))
                    .header("Authorization", "OAuth " + pageToken)
                    .header("file_url", video.getPublicUrl().trim())
                    .retrieve()
                    .toBodilessEntity();

            MultiValueMap<String, String> finishForm = new LinkedMultiValueMap<>();
            finishForm.add("upload_phase", "finish");
            finishForm.add("video_id", started.videoId());
            finishForm.add("video_state", "PUBLISHED");
            finishForm.add("description", captionText);
            finishForm.add("access_token", pageToken);

            FinishReelResponse finished = restClient.post()
                    .uri(GRAPH_BASE + "/" + pageId + "/video_reels")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(finishForm)
                    .retrieve()
                    .body(FinishReelResponse.class);
            if (finished != null && Boolean.FALSE.equals(finished.success())) {
                throw new IllegalStateException("Facebook video_reels finish phase returned success=false");
            }

            return new PublishResult(started.videoId(), "https://www.facebook.com/reel/" + started.videoId());
        } catch (RestClientResponseException ex) {
            throw new IllegalStateException("Facebook Graph API error HTTP " + ex.getStatusCode().value()
                    + ": " + ex.getResponseBodyAsString(), ex);
        }
    }

    private String resolvePageToken(String pageId, String userToken) {
        try {
            PageTokenResponse resp = restClient.get()
                    .uri(URI.create(GRAPH_BASE + "/" + pageId + "?fields=access_token&access_token=" + userToken))
                    .retrieve()
                    .body(PageTokenResponse.class);
            if (resp != null && StringUtils.hasText(resp.accessToken())) {
                return resp.accessToken();
            }
        } catch (Exception ignored) {
            // If token is already a Page access token or lookup omits access_token, continue with it directly.
        }
        return userToken;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageTokenResponse(@JsonProperty("access_token") String accessToken) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StartReelResponse(
            @JsonProperty("video_id") String videoId,
            @JsonProperty("upload_url") String uploadUrl
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FinishReelResponse(Boolean success) {}
}
