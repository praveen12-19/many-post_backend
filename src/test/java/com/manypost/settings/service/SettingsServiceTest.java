package com.manypost.settings.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.manypost.common.domain.CaptionLanguage;
import com.manypost.common.domain.Platform;
import com.manypost.common.exception.ValidationException;
import com.manypost.settings.dto.SettingsResponse;
import com.manypost.settings.dto.UpdateSettingsRequest;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.query.FluentQuery;

class SettingsServiceTest {

    private SettingsEntity stored;
    private SettingsService service;

    @BeforeEach
    void setUp() {
        stored = new SettingsEntity();
        stored.setId(1);
        stored.setPostsPerDay(1);
        stored.setPostTimes(List.of("19:00"));
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("Asia/Kolkata")); // 15:30 IST
        service = new SettingsService(new InMemorySettingsRepo(stored), clock);
    }

    @Test
    void setPostsPerDay_spreadsTimesEvenlyAndEnforcesBounds() {
        SettingsResponse three = service.setPostsPerDay(3);
        assertEquals(3, three.postsPerDay());
        assertEquals(List.of("12:00", "16:30", "21:00"), three.postTimes());

        assertThrows(ValidationException.class, () -> service.setPostsPerDay(7));
    }

    @Test
    void setTodayOverride_handlesBiggerAndSmallerThanConfigured() {
        service.setPostsPerDay(3); // 12:00, 16:30, 21:00; now is 15:30 IST

        List<String> expanded = service.setTodayOverride(5);
        assertEquals(5, expanded.size());
        assertEquals("12:00", expanded.getFirst());
        assertEquals("21:00", expanded.getLast());

        List<String> reduced = service.setTodayOverride(2);
        assertEquals(List.of("16:30", "21:00"), reduced);
    }

    @Test
    void setBrandHandle_updatesAndClearsCleanly() {
        SettingsResponse updated = service.setBrandHandle("  @nexora_collection_ ");
        assertEquals("@nexora_collection_", updated.brandHandle());

        SettingsResponse cleared = service.setBrandHandle("   ");
        assertNull(cleared.brandHandle());
    }

    @Test
    void updateSettings_normalizesSingleDigitHoursAndClearsTodayOverride() {
        service.setTodayOverride(1);
        UpdateSettingsRequest req = new UpdateSettingsRequest(
                4,
                List.of("9:00", "12:00", "15:00", "18:00"),
                false,
                "@meesho",
                CaptionLanguage.EN,
                List.of("Kurtis"),
                List.of("Women"),
                BigDecimal.valueOf(2.0),
                true,
                List.of(Platform.INSTAGRAM, Platform.YOUTUBE, Platform.FACEBOOK),
                "21:30",
                2
        );

        SettingsResponse updated = service.updateSettings(req);
        assertEquals(4, updated.postsPerDay());
        assertEquals(List.of("09:00", "12:00", "15:00", "18:00"), updated.postTimes());
        assertNull(updated.todayOverride());
    }

    private static class InMemorySettingsRepo implements SettingsRepository {
        private SettingsEntity entity;

        InMemorySettingsRepo(SettingsEntity entity) {
            this.entity = entity;
        }

        @Override public Optional<SettingsEntity> findById(Integer id) { return Optional.ofNullable(entity); }
        @Override public <S extends SettingsEntity> S save(S s) { this.entity = s; return s; }
        @Override public void flush() {}
        @Override public <S extends SettingsEntity> S saveAndFlush(S s) { return save(s); }
        @Override public <S extends SettingsEntity> List<S> saveAllAndFlush(Iterable<S> es) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<SettingsEntity> es) {}
        @Override public void deleteAllByIdInBatch(Iterable<Integer> ids) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public SettingsEntity getOne(Integer id) { return entity; }
        @Override @Deprecated @SuppressWarnings("deprecation") public SettingsEntity getById(Integer id) { return entity; }
        @Override public SettingsEntity getReferenceById(Integer id) { return entity; }
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
        @Override public <S extends SettingsEntity> List<S> saveAll(Iterable<S> es) { return List.of(); }
        @Override public List<SettingsEntity> findAll() { return List.of(entity); }
        @Override public List<SettingsEntity> findAllById(Iterable<Integer> ids) { return List.of(); }
        @Override public boolean existsById(Integer id) { return true; }
        @Override public long count() { return 1; }
        @Override public void deleteById(Integer id) {}
        @Override public void delete(SettingsEntity e) {}
        @Override public void deleteAllById(Iterable<? extends Integer> ids) {}
        @Override public void deleteAll(Iterable<? extends SettingsEntity> es) {}
        @Override public void deleteAll() {}
        @Override public List<SettingsEntity> findAll(Sort sort) { return findAll(); }
        @Override public Page<SettingsEntity> findAll(Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends SettingsEntity> Page<S> findAll(Example<S> example, Pageable p) { return Page.empty(); }
        @Override public <S extends SettingsEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends SettingsEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends SettingsEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> q) { return null; }
    }
}
