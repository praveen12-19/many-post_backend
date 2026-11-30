package com.manypost.video.repository;

import com.manypost.common.domain.VideoStatus;
import com.manypost.video.entity.VideoEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VideoRepository extends JpaRepository<VideoEntity, UUID> {

    List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(
            VideoStatus status,
            Instant cutoff
    );
}
