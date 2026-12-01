package com.manypost.website;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Instant;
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

class NexoraWebsiteSyncServiceTest {

    @Test
    void syncBeforePublish_postsProductAndStoresUrlWhenEnabled() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://nexora.example/api/products"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-API-Key", "secret-nexora-key"))
                .andRespond(withSuccess("""
                        {"id":"prod_1","slug":"cotton-kurti","url":"https://nexora.example/products/cotton-kurti"}
                        """, MediaType.APPLICATION_JSON));

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null, null,
                null, null, new AppProperties.Scheduler(true),
                new AppProperties.Nexora(true, "https://nexora.example/", "secret-nexora-key")
        );
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();
        VideoEntity video = sampleVideo();
        videoRepo.save(video);

        NexoraWebsiteSyncService service = new NexoraWebsiteSyncService(props, videoRepo, builder.build());
        service.syncBeforePublish(video);

        VideoEntity updated = videoRepo.findById(video.getId()).orElseThrow();
        assertEquals("prod_1", updated.getWebsiteProductId());
        assertEquals("https://nexora.example/products/cotton-kurti", updated.getWebsiteProductUrl());
        server.verify();
    }

    @Test
    void syncBeforePublish_skipsWhenDisabledAndHandlesApiFailureGracefully() {
        AppProperties disabledProps = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null, null,
                null, null, new AppProperties.Scheduler(true),
                new AppProperties.Nexora(false, "", "")
        );
        InMemoryVideoRepo videoRepo = new InMemoryVideoRepo();
        VideoEntity video = sampleVideo();
        videoRepo.save(video);

        NexoraWebsiteSyncService disabledService = new NexoraWebsiteSyncService(disabledProps, videoRepo, RestClient.builder().build());
        disabledService.syncBeforePublish(video);
        assertNull(video.getWebsiteProductUrl());

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://nexora.example/api/products"))
                .andRespond(withServerError());

        AppProperties enabledProps = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null, null,
                null, null, new AppProperties.Scheduler(true),
                new AppProperties.Nexora(true, "https://nexora.example", "k1")
        );
        NexoraWebsiteSyncService failingService = new NexoraWebsiteSyncService(enabledProps, videoRepo, builder.build());
        failingService.syncBeforePublish(video);
        assertNull(video.getWebsiteProductUrl());
        server.verify();
    }

    private VideoEntity sampleVideo() {
        VideoEntity v = new VideoEntity();
        v.setId(UUID.randomUUID());
        v.setStorageKey("videos/1");
        v.setProductName("Cotton Kurti");
        v.setCategory("Kurtis");
        v.setGender("Women");
        v.setDescription("Printed kurti");
        v.setAffiliateLink("https://meesho.com/kurti");
        v.setImageUrl("https://cdn/img.jpg");
        v.setStatus(VideoStatus.APPROVED);
        v.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        return v;
    }

    private static class InMemoryVideoRepo implements VideoRepository {
        final Map<UUID, VideoEntity> store = new HashMap<>();
        @Override public List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(VideoStatus s, Instant c) { return List.of(); }
        @Override public Page<VideoEntity> findByStatusOrderByCreatedAtDesc(VideoStatus s, Pageable p) { return Page.empty(); }
        @Override public Page<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s, Pageable p) { return Page.empty(); }
        @Override public List<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s) { return List.of(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus s) { return Optional.empty(); }
        @Override public Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus s) { return Optional.empty(); }
        @Override public long countByStatus(VideoStatus s) { return 0; }
        @Override public Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> S save(S e) { store.put(e.getId(), e); return e; }
        @Override public Optional<VideoEntity> findById(UUID id) { return Optional.ofNullable(store.get(id)); }
        @Override public void flush() {}
        @Override public <S extends VideoEntity> S saveAndFlush(S e) { return save(e); }
        @Override public <S extends VideoEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<VideoEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public VideoEntity getOne(UUID id) { return store.get(id); }
        @Override @Deprecated @SuppressWarnings("deprecation") public VideoEntity getById(UUID id) { return store.get(id); }
        @Override public VideoEntity getReferenceById(UUID id) { return store.get(id); }
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> ex) { return List.of(); }
        @Override public <S extends VideoEntity> List<S> findAll(Example<S> ex, Sort s) { return List.of(); }
        @Override public <S extends VideoEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public List<VideoEntity> findAll() { return List.copyOf(store.values()); }
        @Override public List<VideoEntity> findAllById(Iterable<UUID> ids) { return List.of(); }
        @Override public boolean existsById(UUID id) { return store.containsKey(id); }
        @Override public long count() { return store.size(); }
        @Override public void deleteById(UUID id) {}
        @Override public void delete(VideoEntity e) {}
        @Override public void deleteAllById(Iterable<? extends UUID> ids) {}
        @Override public void deleteAll(Iterable<? extends VideoEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<VideoEntity> findAll(Sort s) { return findAll(); }
        @Override public Page<VideoEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> Optional<S> findOne(Example<S> ex) { return Optional.empty(); }
        @Override public <S extends VideoEntity> Page<S> findAll(Example<S> ex, Pageable p) { return Page.empty(); }
        @Override public <S extends VideoEntity> long count(Example<S> ex) { return 0; }
        @Override public <S extends VideoEntity> boolean exists(Example<S> ex) { return false; }
        @Override public <S extends VideoEntity, R> R findBy(Example<S> ex, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }
}
