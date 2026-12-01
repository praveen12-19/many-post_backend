package com.manypost.platform.repository;

import com.manypost.platform.entity.PlatformTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformTokenRepository extends JpaRepository<PlatformTokenEntity, String> {
}
