package com.manypost.settings.controller;

import com.manypost.settings.dto.SettingsResponse;
import com.manypost.settings.dto.UpdateSettingsRequest;
import com.manypost.settings.service.SettingsService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final SettingsService settingsService;

    public SettingsController(SettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping
    public SettingsResponse getSettings() {
        return settingsService.getSettings();
    }

    @PutMapping
    public SettingsResponse updateSettings(@Valid @RequestBody UpdateSettingsRequest request) {
        return settingsService.updateSettings(request);
    }

    @PostMapping("/pause")
    public SettingsResponse pause() {
        return settingsService.pause();
    }

    @PostMapping("/resume")
    public SettingsResponse resume() {
        return settingsService.resume();
    }
}
