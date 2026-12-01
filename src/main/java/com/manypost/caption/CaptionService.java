package com.manypost.caption;

import com.manypost.common.domain.Platform;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.video.entity.VideoEntity;

public interface CaptionService {

    GeneratedCaption generate(VideoEntity video, Platform platform, SettingsEntity settings);
}
