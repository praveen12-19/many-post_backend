package com.manypost.posting.port;

import com.manypost.video.entity.VideoEntity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

public interface WebsiteSyncHook {

    void syncBeforePublish(VideoEntity video);

    @Configuration
    class DefaultConfig {
        @Bean
        @ConditionalOnMissingBean(WebsiteSyncHook.class)
        public WebsiteSyncHook defaultWebsiteSyncHook() {
            return video -> {};
        }
    }
}
