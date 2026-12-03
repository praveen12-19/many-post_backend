package com.manypost.stats.collector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.Platform;
import com.manypost.common.security.TokenCryptoService;
import com.manypost.platform.entity.PlatformTokenEntity;
import com.manypost.platform.repository.PlatformTokenRepository;
import com.manypost.platform.service.PlatformTokenService;
import com.manypost.stats.collector.PlatformStatsCollector.CollectedPostStats;
import com.manypost.stats.entity.PostEntity;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CollectorsTest {

    private PlatformTokenService tokenService() {
        byte[] keyBytes = new byte[32];
        for (int i = 0; i < 32; i++) {
            keyBytes[i] = (byte) (i + 7);
        }
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null,
                new AppProperties.Security(Base64.getEncoder().encodeToString(keyBytes)),
                null, null, null, null,
                new AppProperties.Meta("app", "sec", "meta-tok", "ig-99", "page-88"),
                new AppProperties.Google("g-id", "g-sec", "http://localhost/cb"),
                new AppProperties.Scheduler(true)
        );
        TokenCryptoService crypto = new TokenCryptoService(props);
        InMemoryTokenRepo repo = new InMemoryTokenRepo();
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("UTC"));
        PlatformTokenService service = new PlatformTokenService(repo, crypto, props, clock, RestClient.builder());
        service.saveToken(Platform.YOUTUBE, "yt-tok", "yt-ref", Instant.parse("2026-12-01T12:00:00Z"), Map.of());
        return service;
    }

    @Test
    void youtubeCollector_fetchesVideoStatsAndSubscribers() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://www.googleapis.com/youtube/v3/videos?part=statistics&id=yt_v1"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer yt-tok"))
                .andRespond(withSuccess("""
                        {"items":[{"statistics":{"viewCount":"1250","likeCount":"90","commentCount":"12"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://www.googleapis.com/youtube/v3/channels?part=statistics&mine=true"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"items":[{"statistics":{"subscriberCount":"450"}}]}
                        """, MediaType.APPLICATION_JSON));

        YouTubeStatsCollector collector = new YouTubeStatsCollector(tokenService(), builder.build());
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setPlatformPostId("yt_v1");

        CollectedPostStats stats = collector.fetchPostStats(post);
        assertEquals(1250L, stats.views());
        assertEquals(90L, stats.likes());
        assertEquals(12L, stats.comments());
        assertEquals(450L, collector.fetchFollowerCount());
        server.verify();
    }

    @Test
    void instagramCollector_fetchesLikesInsightsAndFollowers() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://graph.facebook.com/v21.0/ig_1?fields=like_count,comments_count&access_token=meta-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"like_count\":44,\"comments_count\":5}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v21.0/ig_1/insights?metric=plays,saved,shares&access_token=meta-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"data":[{"name":"plays","values":[{"value":820}]},{"name":"saved","values":[{"value":18}]},{"name":"shares","values":[{"value":6}]}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v21.0/ig-99?fields=followers_count&access_token=meta-tok"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"followers_count\":1200}", MediaType.APPLICATION_JSON));

        InstagramStatsCollector collector = new InstagramStatsCollector(tokenService(), builder.build());
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setPlatformPostId("ig_1");

        CollectedPostStats stats = collector.fetchPostStats(post);
        assertEquals(820L, stats.views());
        assertEquals(44L, stats.likes());
        assertEquals(18L, stats.saves());
        assertEquals(6L, stats.shares());
        assertEquals(1200L, collector.fetchFollowerCount());
        server.verify();
    }

    @Test
    void facebookCollector_fetchesViewsLikesAndFollowers() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://graph.facebook.com/v21.0/page-88?fields=access_token&access_token=meta-tok"))
                .andRespond(withSuccess("{\"access_token\":\"pg-tok\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v21.0/fb_1?fields=views,likes.summary(true),comments.summary(true)&access_token=pg-tok"))
                .andRespond(withSuccess("""
                        {"views":610,"likes":{"summary":{"total_count":30}},"comments":{"summary":{"total_count":4}}}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v21.0/page-88?fields=access_token&access_token=meta-tok"))
                .andRespond(withSuccess("{\"access_token\":\"pg-tok\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v21.0/page-88?fields=followers_count&access_token=pg-tok"))
                .andRespond(withSuccess("{\"followers_count\":320}", MediaType.APPLICATION_JSON));

        FacebookStatsCollector collector = new FacebookStatsCollector(tokenService(), builder.build());
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setPlatformPostId("fb_1");

        CollectedPostStats stats = collector.fetchPostStats(post);
        assertEquals(610L, stats.views());
        assertEquals(30L, stats.likes());
        assertEquals(4L, stats.comments());
        assertEquals(320L, collector.fetchFollowerCount());
        server.verify();
    }

    @Test
    void facebookCollector_fallsBackToVideoInsightsWhenViewsZero() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://graph.facebook.com/v21.0/page-88?fields=access_token&access_token=meta-tok"))
                .andRespond(withSuccess("{\"access_token\":\"pg-tok\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v21.0/fb_reel_1?fields=views,likes.summary(true),comments.summary(true)&access_token=pg-tok"))
                .andRespond(withSuccess("""
                        {"views":0,"likes":{"summary":{"total_count":5}},"comments":{"summary":{"total_count":1}}}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v21.0/fb_reel_1/video_insights?metric=blue_reels_play_count,fb_reels_total_plays,total_video_views&access_token=pg-tok"))
                .andRespond(withSuccess("""
                        {"data":[{"name":"blue_reels_play_count","values":[{"value":145}]},{"name":"fb_reels_total_plays","values":[{"value":160}]}]}
                        """, MediaType.APPLICATION_JSON));

        FacebookStatsCollector collector = new FacebookStatsCollector(tokenService(), builder.build());
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setPlatformPostId("fb_reel_1");

        CollectedPostStats stats = collector.fetchPostStats(post);
        assertEquals(160L, stats.views());
        assertEquals(5L, stats.likes());
        assertEquals(1L, stats.comments());
        server.verify();
    }

    private static class InMemoryTokenRepo implements PlatformTokenRepository {
        final Map<String, PlatformTokenEntity> store = new HashMap<>();
        @Override public <S extends PlatformTokenEntity> S save(S e) { store.put(e.getPlatform(), e); return e; }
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
