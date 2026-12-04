package com.manypost.video.service;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class VideoProcessingWorker {

    private static final Logger log = LoggerFactory.getLogger(VideoProcessingWorker.class);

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

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void recoverStuckProcessingVideos() {
        if (props.media() != null && !props.media().processingEnabled()) {
            return;
        }
        List<VideoEntity> stuck = videoRepository.findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.PROCESSING);
        if (stuck.isEmpty()) {
            return;
        }
        for (VideoEntity video : stuck) {
            video.setStatus(VideoStatus.UPLOADED);
            videoRepository.save(video);
        }
        log.info("Recovered {} video(s) stuck in PROCESSING back to UPLOADED", stuck.size());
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
