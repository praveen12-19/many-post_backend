package com.manypost.telegram.port;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DefaultTriggersConfig {

    @Bean
    @ConditionalOnMissingBean(PostingTrigger.class)
    public PostingTrigger defaultPostingTrigger() {
        return () -> "Posting scheduler is not enabled yet (Phase 5).";
    }

    @Bean
    @ConditionalOnMissingBean(ReportTrigger.class)
    public ReportTrigger defaultReportTrigger() {
        return () -> "Daily analytics report is not enabled yet (Phase 7).";
    }
}
