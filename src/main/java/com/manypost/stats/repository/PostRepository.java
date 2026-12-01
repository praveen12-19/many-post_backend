package com.manypost.stats.repository;

import com.manypost.stats.entity.PostEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostRepository extends JpaRepository<PostEntity, UUID> {

    List<PostEntity> findByVideoId(UUID videoId);
}
