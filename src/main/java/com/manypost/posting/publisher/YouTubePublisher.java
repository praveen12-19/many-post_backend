package com.manypost.posting.publisher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.manypost.caption.GeneratedCaption;
import com.manypost.common.domain.Platform;
import com.manypost.platform.service.PlatformTokenService;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.video.entity.VideoEntity;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Service
public class YouTubePublisher implements PlatformPublisher {

    private static final String UPLOAD_INIT_URL =
            "https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status";

    private final PlatformTokenService tokenService;
    private final StorageService storageService;
    private final RestClient restClient;

    @Autowired
    public YouTubePublisher(
            PlatformTokenService tokenService,
            StorageService storageService,
            RestClient.Builder restClientBuilder
    ) {
        this(tokenService, storageService, buildClient(restClientBuilder));
    }

    YouTubePublisher(
            PlatformTokenService tokenService,
            StorageService storageService,
            RestClient restClient
    ) {
        this.tokenService = tokenService;
        this.storageService = storageService;
        this.restClient = restClient;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(15));
        factory.setReadTimeout(Duration.ofMinutes(3));
        return builder.requestFactory(factory).build();
    }

    @Override
    public Platform platform() {
        return Platform.YOUTUBE;
    }

    @Override
    public PublishResult publish(VideoEntity video, GeneratedCaption caption) {
        String sourceRef = StringUtils.hasText(video.getPublicUrl()) ? video.getPublicUrl() : video.getStorageKey();
        if (!StringUtils.hasText(sourceRef)) {
            throw new IllegalStateException("Video source URL/key is missing for YouTube upload");
        }

        String accessToken = tokenService.getYouTubeAccessToken();
        Path tempVideo = null;
        try {
            tempVideo = Files.createTempFile("manypost-yt-", ".mp4");
            storageService.download(sourceRef, tempVideo, StorageResourceType.VIDEO);
            long contentLength = Files.size(tempVideo);

            Map<String, Object> metadata = buildMetadata(video, caption);
            ResponseEntity<Void> initResp = restClient.post()
                    .uri(URI.create(UPLOAD_INIT_URL))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("X-Upload-Content-Length", String.valueOf(contentLength))
                    .header("X-Upload-Content-Type", "video/mp4")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(metadata)
                    .retrieve()
                    .toBodilessEntity();

            URI uploadUri = initResp.getHeaders().getLocation();
            if (uploadUri == null) {
                throw new IllegalStateException("YouTube resumable upload did not return a Location header");
            }

            YouTubeVideoResponse uploaded = restClient.put()
                    .uri(uploadUri)
                    .contentType(MediaType.parseMediaType("video/mp4"))
                    .body(new FileSystemResource(tempVideo))
                    .retrieve()
                    .body(YouTubeVideoResponse.class);

            if (uploaded == null || !StringUtils.hasText(uploaded.id())) {
                throw new IllegalStateException("YouTube upload response missing video id");
            }
            return new PublishResult(uploaded.id(), "https://youtube.com/shorts/" + uploaded.id());
        } catch (IOException ex) {
            throw new IllegalStateException("Failed preparing video file for YouTube upload", ex);
        } finally {
            if (tempVideo != null) {
                try {
                    Files.deleteIfExists(tempVideo);
                } catch (IOException ignored) {
                    // Best-effort cleanup.
                }
            }
        }
    }

    private Map<String, Object> buildMetadata(VideoEntity video, GeneratedCaption caption) {
        String rawTitle = caption != null && StringUtils.hasText(caption.title())
                ? caption.title().trim()
                : (StringUtils.hasText(video.getProductName()) ? video.getProductName().trim() : "Featured Find");
        if (rawTitle.length() > 100) {
            rawTitle = rawTitle.substring(0, 100);
        }

        String desc = caption != null && StringUtils.hasText(caption.body()) ? caption.body().trim() : "";
        if (!desc.toLowerCase().contains("#shorts")) {
            desc = desc.isEmpty() ? "#Shorts" : desc + "\n\n#Shorts";
        }

        List<String> tags = caption != null && caption.tags() != null
                ? caption.tags().stream().filter(StringUtils::hasText).limit(5).toList()
                : List.of("Shorts");

        Map<String, Object> snippet = new LinkedHashMap<>();
        snippet.put("title", rawTitle);
        snippet.put("description", desc);
        snippet.put("tags", tags);
        snippet.put("categoryId", "22");

        Map<String, Object> status = new LinkedHashMap<>();
        status.put("privacyStatus", "public");
        status.put("selfDeclaredMadeForKids", false);

        return Map.of("snippet", snippet, "status", status);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record YouTubeVideoResponse(String id) {}
}
