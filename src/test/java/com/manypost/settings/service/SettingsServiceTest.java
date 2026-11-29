package com.manypost.settings.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.manypost.common.domain.CaptionLanguage;
import com.manypost.common.domain.Platform;
import com.manypost.common.exception.ValidationException;
import com.manypost.settings.dto.UpdateSettingsRequest;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneId.of("Asia/Kolkata"));

    private FakeSettingsRepository settingsRepository;
    private SettingsService settingsService;

    @BeforeEach
    void setUp() {
        settingsRepository = new FakeSettingsRepository();
        settingsService = new SettingsService(settingsRepository, FIXED_CLOCK);
    }

    @Test
    void validateTimes_throwsWhenCountMismatch() {
        assertThrows(ValidationException.class, () ->
                settingsService.validateAndSortTimes(2, List.of("19:00")));
    }

    @Test
    void validateTimes_throwsWhenLessThan90MinutesApart() {
        assertThrows(ValidationException.class, () ->
                settingsService.validateAndSortTimes(2, List.of("12:00", "13:00")));
    }

    @Test
    void validateTimes_successWhenAtLeast90MinutesApart() {
        List<String> sorted = settingsService.validateAndSortTimes(2, List.of("19:00", "12:00"));
        assertEquals(List.of("12:00", "19:00"), sorted);
    }

    @Test
    void getSettings_expiresStaleTodayOverride() {
        SettingsEntity initial = new SettingsEntity();
        initial.setId(1);
        initial.setTodayOverride(3);
        initial.setTodayOverrideDate(LocalDate.of(2026, 11, 28));
        settingsRepository.current = initial;

        var response = settingsService.getSettings();
        assertEquals(null, response.todayOverride());
        assertEquals(null, response.todayOverrideDate());
    }

    @Test
    void updateSettings_updatesFieldsAndReturnsResponse() {
        SettingsEntity initial = new SettingsEntity();
        initial.setId(1);
        settingsRepository.current = initial;

        UpdateSettingsRequest request = new UpdateSettingsRequest(
                2,
                List.of("10:00", "19:00"),
                false,
                "@meesho",
                CaptionLanguage.EN_TA,
                List.of("Kurtis", "Sarees"),
                List.of("Women"),
                BigDecimal.valueOf(2.5),
                true,
                List.of(Platform.INSTAGRAM, Platform.YOUTUBE),
                "22:00",
                3
        );

        var response = settingsService.updateSettings(request);

        assertEquals(2, response.postsPerDay());
        assertEquals(List.of("10:00", "19:00"), response.postTimes());
        assertEquals(CaptionLanguage.EN_TA, response.captionLanguage());
        assertTrue(response.autoPublish());
        assertEquals(3, response.lowQueueThreshold());
    }

    @Test
    void pauseAndResume_togglesState() {
        SettingsEntity initial = new SettingsEntity();
        initial.setId(1);
        initial.setPaused(false);
        settingsRepository.current = initial;

        var paused = settingsService.pause();
        assertTrue(paused.paused());

        var resumed = settingsService.resume();
        assertFalse(resumed.paused());
    }

    private static class FakeSettingsRepository implements SettingsRepository {
        SettingsEntity current;

        @Override
        public Optional<SettingsEntity> findById(Integer id) {
            return Optional.ofNullable(current);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <S extends SettingsEntity> S save(S entity) {
            this.current = entity;
            return entity;
        }

        @Override public void flush() {}
        @Override public <S extends SettingsEntity> S saveAndFlush(S entity) { return save(entity); }
        @Override public <S extends SettingsEntity> List<S> saveAllAndFlush(Iterable<S> entities) { return List.of(); }
        @Override public void deleteAllInBatch(Iterable<SettingsEntity> entities) {}
        @Override public void deleteAllByIdInBatch(Iterable<Integer> integers) {}
        @Override public void deleteAllInBatch() {}
        @Override @Deprecated @SuppressWarnings("deprecation") public SettingsEntity getOne(Integer id) { return current; }
        @Override @Deprecated @SuppressWarnings("deprecation") public SettingsEntity getById(Integer id) { return current; }
        @Override public SettingsEntity getReferenceById(Integer id) { return current; }
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> example) { return List.of(); }
        @Override public <S extends SettingsEntity> List<S> findAll(Example<S> example, Sort sort) { return List.of(); }
        @Override public <S extends SettingsEntity> List<S> saveAll(Iterable<S> entities) { return List.of(); }
        @Override public List<SettingsEntity> findAll() { return List.of(); }
        @Override public List<SettingsEntity> findAllById(Iterable<Integer> integers) { return List.of(); }
        @Override public boolean existsById(Integer id) { return current != null; }
        @Override public long count() { return current != null ? 1 : 0; }
        @Override public void deleteById(Integer id) { current = null; }
        @Override public void delete(SettingsEntity entity) { current = null; }
        @Override public void deleteAllById(Iterable<? extends Integer> integers) { current = null; }
        @Override public void deleteAll(Iterable<? extends SettingsEntity> entities) { current = null; }
        @Override public void deleteAll() { current = null; }
        @Override public List<SettingsEntity> findAll(Sort sort) { return List.of(); }
        @Override public Page<SettingsEntity> findAll(Pageable pageable) { return Page.empty(); }
        @Override public <S extends SettingsEntity> Optional<S> findOne(Example<S> example) { return Optional.empty(); }
        @Override public <S extends SettingsEntity> Page<S> findAll(Example<S> example, Pageable pageable) { return Page.empty(); }
        @Override public <S extends SettingsEntity> long count(Example<S> example) { return 0; }
        @Override public <S extends SettingsEntity> boolean exists(Example<S> example) { return false; }
        @Override public <S extends SettingsEntity, R> R findBy(Example<S> example, Function<FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { return null; }
    }
}
