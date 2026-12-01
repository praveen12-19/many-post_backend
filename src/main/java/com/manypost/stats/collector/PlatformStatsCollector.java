package com.manypost.stats.collector;

import com.manypost.common.domain.Platform;
import com.manypost.stats.entity.PostEntity;

public interface PlatformStatsCollector {

    Platform platform();

    CollectedPostStats fetchPostStats(PostEntity post);

    Long fetchFollowerCount();

    record CollectedPostStats(
            long views,
            long likes,
            long comments,
            long shares,
            long saves,
            Integer subscribersGained
    ) {}
}
