package com.manypost.stats.repository;

import com.manypost.common.domain.Platform;
import com.manypost.common.domain.PostStatus;
import com.manypost.stats.entity.PostEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostRepository extends JpaRepository<PostEntity, UUID> {

    List<PostEntity> findByVideoId(UUID videoId);

    Optional<PostEntity> findByVideoIdAndPlatform(UUID videoId, Platform platform);

    Page<PostEntity> findAllByOrderByPublishedAtDesc(Pageable pageable);

    List<PostEntity> findByStatusAndPublishedAtAfter(PostStatus status, Instant publishedAfter);

    void deleteByVideoId(UUID videoId);
}
