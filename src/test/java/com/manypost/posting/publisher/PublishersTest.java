package com.manypost.posting.publisher;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.manypost.caption.GeneratedCaption;
import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.Platform;
import com.manypost.common.security.TokenCryptoService;
import com.manypost.platform.entity.PlatformTokenEntity;
import com.manypost.platform.repository.PlatformTokenRepository;
import com.manypost.platform.service.PlatformTokenService;
import com.manypost.storage.DirectUploadParams;
import com.manypost.storage.StorageObjectSummary;
import com.manypost.storage.StorageResourceType;
import com.manypost.storage.StorageService;
import com.manypost.storage.StorageUploadResult;
import com.manypost.video.entity.VideoEntity;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PublishersTest {

    private PlatformTokenService tokenServiceWithMetaAndYt(RestClient.Builder oauthBuilder) {
        byte[] keyBytes = new byte[32];
        for (int i = 0; i < 32; i++) {
            keyBytes[i] = (byte) (i + 2);
        }
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null,
                new AppProperties.Security(Base64.getEncoder().encodeToString(keyBytes)),
                null, null, null, null,
                new AppProperties.Meta("app", "sec", "meta-user-tok", "17841400", "98765432"),
                new AppProperties.Google("g-id", "g-sec", "http://localhost/cb"),
                new AppProperties.Scheduler(true)
        );
        TokenCryptoService crypto = new TokenCryptoService(props);
        InMemoryTokenRepo repo = new InMemoryTokenRepo();
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("UTC"));
        PlatformTokenService service = new PlatformTokenService(
                repo, crypto, props, clock,
                oauthBuilder
        );
        service.saveToken(Platform.YOUTUBE, "yt-access-1", "yt-refresh-1",
                Instant.parse("2026-12-01T12:00:00Z"), Map.of());
        return service;
    }

    @Test
    void youtubePublisher_uploadsResumableShort() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        HttpHeaders initHeaders = new HttpHeaders();
        initHeaders.setLocation(URI.create("https://upload.youtube.example/session/abc"));
        server.expect(requestTo("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer yt-access-1"))
                .andRespond(withNoContent().headers(initHeaders));

        server.expect(requestTo("https://upload.youtube.example/session/abc"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("{\"id\":\"yt_short_99\"}", MediaType.APPLICATION_JSON));

        PlatformTokenService tokens = tokenServiceWithMetaAndYt(RestClient.builder());
        YouTubePublisher publisher = new YouTubePublisher(tokens, new StubVideoStorage(), builder.build());

        VideoEntity video = sampleVideo();
        PublishResult result = publisher.publish(video, new GeneratedCaption("Cotton Kurti", "Check it out!", List.of("Fashion")));

        assertEquals("yt_short_99", result.platformPostId());
        assertEquals("https://youtube.com/shorts/yt_short_99", result.postUrl());
        server.verify();
    }

    @Test
    void instagramPublisher_createsPollsAndPublishesReel() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://graph.facebook.com/v21.0/17841400/media"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("meeshoapp")))
                .andExpect(content().string(containsString("meeshocreatorclub")))
                .andRespond(withSuccess("{\"id\":\"creation_1\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/creation_1?fields=status_code,status&access_token=meta-user-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"status_code\":\"IN_PROGRESS\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/creation_1?fields=status_code,status&access_token=meta-user-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"status_code\":\"FINISHED\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/17841400/media_publish"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"ig_media_77\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/ig_media_77?fields=permalink&access_token=meta-user-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"permalink\":\"https://www.instagram.com/reel/Cxyz/\"}", MediaType.APPLICATION_JSON));

        PlatformTokenService tokens = tokenServiceWithMetaAndYt(RestClient.builder());
        InstagramPublisher publisher = new InstagramPublisher(tokens, builder.build(), ms -> {});

        PublishResult result = publisher.publish(sampleVideo(), new GeneratedCaption(null, "Kurti caption", List.of()));
        assertEquals("ig_media_77", result.platformPostId());
        assertEquals("https://www.instagram.com/reel/Cxyz/", result.postUrl());
        server.verify();
    }

    @Test
    void instagramPublisher_retriesWithoutUserTagsWhenRejected() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://graph.facebook.com/v21.0/17841400/media"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("user_tags")))
                .andRespond(withBadRequest().body("{\"error\":{\"message\":\"Invalid user_tags\"}}"));

        server.expect(requestTo("https://graph.facebook.com/v21.0/17841400/media"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"creation_fallback\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/creation_fallback?fields=status_code,status&access_token=meta-user-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"status_code\":\"FINISHED\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/17841400/media_publish"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"ig_media_88\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/ig_media_88?fields=permalink&access_token=meta-user-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"permalink\":\"https://www.instagram.com/reel/Fallback/\"}", MediaType.APPLICATION_JSON));

        PlatformTokenService tokens = tokenServiceWithMetaAndYt(RestClient.builder());
        InstagramPublisher publisher = new InstagramPublisher(tokens, builder.build(), ms -> {});

        PublishResult result = publisher.publish(sampleVideo(), new GeneratedCaption(null, "Kurti caption", List.of()));
        assertEquals("ig_media_88", result.platformPostId());
        server.verify();
    }

    @Test
    void facebookPublisher_executesReelsStartUploadAndFinish() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://graph.facebook.com/v21.0/98765432?fields=access_token&access_token=meta-user-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"access_token\":\"page-tok-1\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/98765432/video_reels"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"video_id\":\"fb_vid_55\",\"upload_url\":\"https://rupload.facebook.com/video-upload/v21.0/fb_vid_55\"}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://rupload.facebook.com/video-upload/v21.0/fb_vid_55"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "OAuth page-tok-1"))
                .andExpect(header("file_url", "https://res.cloudinary.com/demo/video/upload/v1/vid.mp4"))
                .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://graph.facebook.com/v21.0/98765432/video_reels"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));

        PlatformTokenService tokens = tokenServiceWithMetaAndYt(RestClient.builder());
        FacebookPublisher publisher = new FacebookPublisher(tokens, builder.build());

        PublishResult result = publisher.publish(sampleVideo(), new GeneratedCaption(null, "FB reel caption", List.of()));
        assertEquals("fb_vid_55", result.platformPostId());
        assertEquals("https://www.facebook.com/reel/fb_vid_55", result.postUrl());
        server.verify();
    }

    private VideoEntity sampleVideo() {
        VideoEntity v = new VideoEntity();
        v.setId(UUID.randomUUID());
        v.setStorageKey("videos/123");
        v.setPublicUrl("https://res.cloudinary.com/demo/video/upload/v1/vid.mp4");
        v.setProductName("Cotton Kurti");
        return v;
    }

    private static class StubVideoStorage implements StorageService {
        @Override public String provider() { return "cloudinary"; }
        @Override public DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType) { return null; }
        @Override public StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType) { return null; }
        @Override public String getPublicUrl(String storageKey, StorageResourceType resourceType) { return "https://cdn/" + storageKey; }
        @Override public void download(String keyOrUrl, Path dest, StorageResourceType resourceType) {
            try { Files.writeString(dest, "fake-mp4-bytes"); } catch (IOException ignored) {}
        }
        @Override public void delete(String key, StorageResourceType resourceType, boolean invalidate) {}
        @Override public List<StorageObjectSummary> listOlderThan(String prefix, Instant olderThan, StorageResourceType resourceType) { return List.of(); }
    }

    private static class InMemoryTokenRepo implements PlatformTokenRepository {
        final Map<String, PlatformTokenEntity> store = new HashMap<>();
        @Override public <S extends PlatformTokenEntity> S save(S entity) { store.put(entity.getPlatform(), entity); return entity; }
        @Override public Optional<PlatformTokenEntity> findById(String id) { return Optional.ofNullable(store.get(id)); }
        @Override public void flush() {}
        @Override public <S extends PlatformTokenEntity> S saveAndFlush(S e) { return save(e); }
        @Override public <S extends PlatformTokenEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<PlatformTokenEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<String> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public PlatformTokenEntity getOne(String id) { return store.get(id); }
        @Override @Deprecated @SuppressWarnings("deprecation") public PlatformTokenEntity getById(String id) { return store.get(id); }
        @Override public PlatformTokenEntity getReferenceById(String id) { return store.get(id); }
        @Override public <S extends PlatformTokenEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends PlatformTokenEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
        @Override public <S extends PlatformTokenEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public List<PlatformTokenEntity> findAll() { return List.copyOf(store.values()); }
        @Override public List<PlatformTokenEntity> findAllById(Iterable<String> ids) { return List.of(); }
        @Override public boolean existsById(String id) { return store.containsKey(id); }
        @Override public long count() { return store.size(); }
        @Override public void deleteById(String id) { store.remove(id); }
        @Override public void delete(PlatformTokenEntity e) { store.remove(e.getPlatform()); }
        @Override public void deleteAllById(Iterable<? extends String> ids) {}
        @Override public void deleteAll(Iterable<? extends PlatformTokenEntity> es) {}
        @Override public void deleteAll() { store.clear(); }
        @Override public List<PlatformTokenEntity> findAll(Sort sort) { return findAll(); }
        @Override public Page<PlatformTokenEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends PlatformTokenEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends PlatformTokenEntity> Page<S> findAll(Example<S> example, Pageable p) { return Page.empty(); }
        @Override public <S extends PlatformTokenEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends PlatformTokenEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends PlatformTokenEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }
}
