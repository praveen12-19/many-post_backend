package com.manypost.settings.repository;

import com.manypost.settings.entity.SettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SettingsRepository extends JpaRepository<SettingsEntity, Integer> {
}
