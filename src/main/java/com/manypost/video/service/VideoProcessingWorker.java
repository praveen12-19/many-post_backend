package com.manypost.video.service;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.video.repository.VideoRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class VideoProcessingWorker {

    private final VideoRepository videoRepository;
    private final VideoProcessingService processingService;
    private final AppProperties props;

    public VideoProcessingWorker(
            VideoRepository videoRepository,
            VideoProcessingService processingService,
            AppProperties props
    ) {
        this.videoRepository = videoRepository;
        this.processingService = processingService;
        this.props = props;
    }

    @Scheduled(fixedDelay = 30_000)
    public void pollNextUploadedVideo() {
        if (props.media() != null && !props.media().processingEnabled()) {
            return;
        }
        videoRepository.findFirstByStatusOrderByCreatedAtAsc(VideoStatus.UPLOADED)
                .ifPresent(video -> processingService.processVideo(video.getId()));
    }
}
