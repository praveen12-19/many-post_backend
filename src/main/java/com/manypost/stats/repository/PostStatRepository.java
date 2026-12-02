package com.manypost.stats.repository;

import com.manypost.stats.entity.PostStatEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostStatRepository extends JpaRepository<PostStatEntity, UUID> {

    List<PostStatEntity> findByPostIdOrderByCollectedAtAsc(UUID postId);

    List<PostStatEntity> findByPostIdInOrderByCollectedAtAsc(Collection<UUID> postIds);

    void deleteByPostIdIn(Collection<UUID> postIds);
}
