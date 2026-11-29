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
            return LocalTime.parse(raw.trim());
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
