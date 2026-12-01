package com.manypost.platform.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.Platform;
import com.manypost.common.security.TokenCryptoService;
import com.manypost.platform.dto.PlatformStatusResponse;
import com.manypost.platform.entity.PlatformTokenEntity;
import com.manypost.platform.repository.PlatformTokenRepository;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

class PlatformConnectServiceTest {

    @Test
    void youtubeOAuthStartAndCallback_savesEncryptedTokensAndStatus() {
        byte[] keyBytes = new byte[32];
        for (int i = 0; i < 32; i++) {
            keyBytes[i] = (byte) (i + 5);
        }
        AppProperties props = new AppProperties(
                "Asia/Kolkata",
                null,
                new AppProperties.Cors(List.of("http://localhost:5173")),
                new AppProperties.Security(Base64.getEncoder().encodeToString(keyBytes)),
                null, null, null, null,
                new AppProperties.Meta("app", "sec", "meta-ll", "17841400", "98765432"),
                new AppProperties.Google("g-id", "g-sec", "http://localhost:8080/api/connect/youtube/callback"),
                new AppProperties.Scheduler(true)
        );
        TokenCryptoService crypto = new TokenCryptoService(props);
        InMemoryTokenRepo repo = new InMemoryTokenRepo();
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("UTC"));
        PlatformTokenService tokenService = new PlatformTokenService(repo, crypto, props, clock, RestClient.builder());

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://oauth2.googleapis.com/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"access_token":"yt-access","refresh_token":"yt-refresh","expires_in":3600}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer yt-access"))
                .andRespond(withSuccess("""
                        {"items":[{"snippet":{"title":"Nexora Shorts"}}]}
                        """, MediaType.APPLICATION_JSON));

        PlatformConnectService connectService = new PlatformConnectService(tokenService, repo, props, clock, builder.build());

        List<PlatformStatusResponse> before = connectService.listStatuses();
        assertFalse(before.get(0).connected());
        assertTrue(before.get(1).connected());
        assertTrue(before.get(2).connected());

        String authUrl = connectService.createYouTubeAuthorizationUrl("http://localhost:5173");
        String query = URI.create(authUrl).getRawQuery();
        String state = null;
        for (String param : query.split("&")) {
            if (param.startsWith("state=")) {
                state = URLDecoder.decode(param.substring(6), StandardCharsets.UTF_8);
            }
        }

        String badRedirect = connectService.completeYouTubeCallback("code-1", "tampered-state", null);
        assertTrue(badRedirect.endsWith("/settings?youtube=error&reason=invalid_state"));

        String okRedirect = connectService.completeYouTubeCallback("code-1", state, null);
        assertEquals("http://localhost:5173/settings?youtube=connected", okRedirect);

        List<PlatformStatusResponse> after = connectService.listStatuses();
        assertTrue(after.get(0).connected());
        assertEquals(Platform.YOUTUBE, after.get(0).platform());
        assertEquals("Nexora Shorts", after.get(0).accountLabel());

        connectService.disconnectYouTube();
        assertFalse(connectService.listStatuses().get(0).connected());
        server.verify();
    }

    private static class InMemoryTokenRepo implements PlatformTokenRepository {
        final Map<String, PlatformTokenEntity> store = new HashMap<>();
        @Override public <S extends PlatformTokenEntity> S save(S entity) { store.put(entity.getPlatform(), entity); return entity; }
        @Override public Optional<PlatformTokenEntity> findById(String id) { return Optional.ofNullable(store.get(id)); }
        @Override public void deleteById(String id) { store.remove(id); }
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
