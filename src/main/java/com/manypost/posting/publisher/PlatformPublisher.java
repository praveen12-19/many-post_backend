package com.manypost.posting.publisher;

import com.manypost.caption.GeneratedCaption;
import com.manypost.common.domain.Platform;
import com.manypost.video.entity.VideoEntity;

public interface PlatformPublisher {

    Platform platform();

    PublishResult publish(VideoEntity video, GeneratedCaption caption);
}
