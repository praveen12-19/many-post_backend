package com.manypost.video.repository;

import com.manypost.common.domain.VideoStatus;
import com.manypost.video.entity.VideoEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VideoRepository extends JpaRepository<VideoEntity, UUID> {

    List<VideoEntity> findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(
            VideoStatus status,
            Instant cutoff
    );

    Page<VideoEntity> findByStatusOrderByCreatedAtDesc(VideoStatus status, Pageable pageable);

    Page<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status, Pageable pageable);

    List<VideoEntity> findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status);

    Optional<VideoEntity> findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus status);

    Optional<VideoEntity> findFirstByStatusOrderByCreatedAtAsc(VideoStatus status);

    long countByStatus(VideoStatus status);

    Page<VideoEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
