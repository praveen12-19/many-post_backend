package com.manypost.scheduler.repository;

import com.manypost.scheduler.entity.PostRunEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostRunRepository extends JpaRepository<PostRunEntity, UUID> {

    Optional<PostRunEntity> findFirstByOrderByCreatedAtDesc();

    boolean existsByRunDateAndSlot(LocalDate runDate, String slot);

    Optional<PostRunEntity> findByRunDateAndSlot(LocalDate runDate, String slot);

    List<PostRunEntity> findByVideoId(UUID videoId);
}
