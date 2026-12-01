package com.manypost.stats.repository;

import com.manypost.stats.entity.FollowerSnapshotEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FollowerSnapshotRepository extends JpaRepository<FollowerSnapshotEntity, UUID> {

    Optional<FollowerSnapshotEntity> findByPlatformAndSnapshotDate(String platform, LocalDate snapshotDate);

    Optional<FollowerSnapshotEntity> findFirstByPlatformAndSnapshotDateBeforeOrderBySnapshotDateDesc(
            String platform,
            LocalDate snapshotDate
    );

    List<FollowerSnapshotEntity> findBySnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(LocalDate since);
}
