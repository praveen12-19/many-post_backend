package com.manypost.settings.service;

import com.manypost.common.domain.CaptionLanguage;
import com.manypost.common.domain.Platform;
import com.manypost.common.exception.NotFoundException;
import com.manypost.common.exception.ValidationException;
import com.manypost.settings.dto.SettingsResponse;
import com.manypost.settings.dto.UpdateSettingsRequest;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.repository.SettingsRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter FLEXIBLE_TIME_FORMATTER = DateTimeFormatter.ofPattern("H:mm");

    private final SettingsRepository settingsRepository;
    private final Clock clock;

    public SettingsService(SettingsRepository settingsRepository, Clock clock) {
        this.settingsRepository = settingsRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SettingsEntity getEntity() {
        return settingsRepository.findById(1)
                .orElseThrow(() -> new NotFoundException("Settings row not found"));
    }

    @Transactional(readOnly = true)
    public SettingsResponse getSettings() {
        return toResponse(getEntity());
    }

    @Transactional
    public SettingsResponse updateSettings(UpdateSettingsRequest request) {
        List<String> normalizedTimes = validateAndSortTimes(request.postsPerDay(), request.postTimes());
        validateTimeFormat(request.reportTime(), "reportTime");

        SettingsEntity entity = getEntity();
        entity.setPostsPerDay(request.postsPerDay());
        entity.setPostTimes(normalizedTimes);
        entity.setTodayOverride(null);
        entity.setTodayOverrideDate(null);
        entity.setPaused(request.paused());
        entity.setBrandHandle(request.brandHandle() == null || request.brandHandle().isBlank()
                ? null
                : request.brandHandle().trim());
        entity.setCaptionLanguage(request.captionLanguage().getValue());
        entity.setCategories(cleanList(request.categories()));
        entity.setGenders(cleanList(request.genders()));
        entity.setImageSecond(request.imageSecond());
        entity.setAutoPublish(request.autoPublish());
        entity.setPlatformsEnabled(request.platformsEnabled().stream().distinct().map(Enum::name).toList());
        entity.setReportTime(LocalTime.parse(request.reportTime().trim()).format(TIME_FORMATTER));
        entity.setLowQueueThreshold(request.lowQueueThreshold());

        SettingsEntity saved = settingsRepository.save(entity);
        return toResponse(saved);
    }

    @Transactional
    public SettingsResponse pause() {
        SettingsEntity entity = getEntity();
        entity.setPaused(true);
        return toResponse(settingsRepository.save(entity));
    }

    @Transactional
    public SettingsResponse resume() {
        SettingsEntity entity = getEntity();
        entity.setPaused(false);
        return toResponse(settingsRepository.save(entity));
    }

    @Transactional
    public SettingsResponse setAutoPublish(boolean autoPublish) {
        SettingsEntity entity = getEntity();
        entity.setAutoPublish(autoPublish);
        return toResponse(settingsRepository.save(entity));
    }

    @Transactional
    public SettingsResponse setPostsPerDay(int count) {
        if (count < 1 || count > 6) {
            throw new ValidationException("Posts per day must be between 1 and 6");
        }
        SettingsEntity entity = getEntity();
        List<String> newTimes = spreadTimes(count, entity.getPostTimes());
        entity.setPostsPerDay(count);
        entity.setPostTimes(newTimes);
        entity.setTodayOverride(null);
        entity.setTodayOverrideDate(null);
        return toResponse(settingsRepository.save(entity));
    }

    @Transactional
    public SettingsResponse setPostTimes(List<String> rawTimes) {
        SettingsEntity entity = getEntity();
        List<String> normalized = validateAndSortTimes(entity.getPostsPerDay(), rawTimes);
        entity.setPostTimes(normalized);
        entity.setTodayOverride(null);
        entity.setTodayOverrideDate(null);
        return toResponse(settingsRepository.save(entity));
    }

    @Transactional
    public List<String> setTodayOverride(int count) {
        if (count < 0 || count > 6) {
            throw new ValidationException("Today's post count must be between 0 and 6");
        }
        SettingsEntity entity = getEntity();
        LocalDate todayIst = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        entity.setTodayOverride(count);
        entity.setTodayOverrideDate(todayIst);
        SettingsEntity saved = settingsRepository.save(entity);
        return computeTodaySlots(saved, todayIst, nowIst);
    }

    @Transactional
    public SettingsResponse setBrandHandle(String brandHandle) {
        SettingsEntity entity = getEntity();
        entity.setBrandHandle(brandHandle == null || brandHandle.isBlank() ? null : brandHandle.trim());
        return toResponse(settingsRepository.save(entity));
    }

    public List<String> computeTodaySlots(SettingsEntity entity, LocalDate todayIst, LocalTime nowIst) {
        List<String> configured = entity.getPostTimes() == null ? List.of() : entity.getPostTimes();
        boolean overrideActive = entity.getTodayOverride() != null && todayIst.equals(entity.getTodayOverrideDate());
        if (!overrideActive) {
            return configured;
        }
        int target = entity.getTodayOverride();
        if (target <= 0) {
            return List.of();
        }
        if (target == configured.size()) {
            return configured;
        }
        if (target < configured.size()) {
            return configured.stream()
                    .map(t -> LocalTime.parse(t.trim()))
                    .sorted()
                    .filter(t -> !t.isBefore(nowIst))
                    .limit(target)
                    .map(t -> t.format(TIME_FORMATTER))
                    .toList();
        }
        return spreadTimes(target, configured);
    }

    private List<String> spreadTimes(int count, List<String> existingTimes) {
        if (count == 1) {
            if (existingTimes != null && !existingTimes.isEmpty()) {
                return List.of(validateTimeFormat(existingTimes.getFirst(), "postTimes").format(TIME_FORMATTER));
            }
            return List.of("19:00");
        }

        LocalTime start = LocalTime.of(12, 0);
        LocalTime end = LocalTime.of(21, 0);
        if (existingTimes != null && existingTimes.size() >= 2) {
            List<LocalTime> parsed = existingTimes.stream()
                    .map(t -> validateTimeFormat(t, "postTimes"))
                    .sorted()
                    .toList();
            long spanMinutes = ChronoUnit.MINUTES.between(parsed.getFirst(), parsed.getLast());
            if (spanMinutes >= (long) (count - 1) * 90L) {
                start = parsed.getFirst();
                end = parsed.getLast();
            }
        }

        long totalMinutes = ChronoUnit.MINUTES.between(start, end);
        List<String> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            long offset = Math.round((double) totalMinutes * i / (count - 1));
            result.add(start.plusMinutes(offset).format(TIME_FORMATTER));
        }
        return validateAndSortTimes(count, result);
    }

    public List<String> validateAndSortTimes(int postsPerDay, List<String> postTimes) {
        if (postTimes == null || postTimes.isEmpty()) {
            throw new ValidationException("postTimes cannot be empty");
        }
        if (postTimes.size() != postsPerDay) {
            throw new ValidationException("Number of post times (" + postTimes.size()
                    + ") must equal postsPerDay (" + postsPerDay + ")");
        }

        List<LocalTime> parsed = new ArrayList<>();
        for (String pt : postTimes) {
            parsed.add(validateTimeFormat(pt, "postTimes"));
        }

        Collections.sort(parsed);
        for (int i = 0; i < parsed.size() - 1; i++) {
            long diffMinutes = ChronoUnit.MINUTES.between(parsed.get(i), parsed.get(i + 1));
            if (diffMinutes < 90) {
                throw new ValidationException("Post times must be at least 90 minutes apart: "
                        + parsed.get(i).format(TIME_FORMATTER) + " and " + parsed.get(i + 1).format(TIME_FORMATTER));
            }
        }
        return parsed.stream().map(t -> t.format(TIME_FORMATTER)).toList();
    }

    private LocalTime validateTimeFormat(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new ValidationException("Blank time in " + field);
        }
        try {
            return LocalTime.parse(raw.trim(), FLEXIBLE_TIME_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw new ValidationException("Invalid time format for '" + raw + "' in " + field + ", expected HH:mm");
        }
    }

    private List<String> cleanList(List<String> items) {
        if (items == null) {
            return List.of();
        }
        return items.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private SettingsResponse toResponse(SettingsEntity entity) {
        List<Platform> platforms = entity.getPlatformsEnabled().stream()
                .map(Platform::valueOf)
                .toList();

        LocalDate todayIst = LocalDate.now(clock);
        boolean overrideActive = entity.getTodayOverride() != null
                && todayIst.equals(entity.getTodayOverrideDate());

        return new SettingsResponse(
                entity.getPostsPerDay(),
                entity.getPostTimes(),
                overrideActive ? entity.getTodayOverride() : null,
                overrideActive ? entity.getTodayOverrideDate() : null,
                entity.isPaused(),
                entity.getBrandHandle(),
                CaptionLanguage.fromValue(entity.getCaptionLanguage()),
                entity.getCategories(),
                entity.getGenders(),
                entity.getImageSecond(),
                entity.isAutoPublish(),
                platforms,
                entity.getReportTime(),
                entity.getLowQueueThreshold()
        );
    }
}
