package com.manypost.storage;

import com.manypost.common.config.AppProperties;
import com.manypost.common.domain.VideoStatus;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class StorageCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(StorageCleanupJob.class);

    private final VideoRepository videoRepository;
    private final StorageService storageService;
    private final AppProperties props;
    private final Clock clock;

    public StorageCleanupJob(
            VideoRepository videoRepository,
            StorageService storageService,
            AppProperties props,
            Clock clock
    ) {
        this.videoRepository = videoRepository;
        this.storageService = storageService;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "UTC")
    public void runCleanup() {
        Instant now = clock.instant();
        cleanupExpiredPostedVideos(now);
        cleanupTempFiles(now.minus(1, ChronoUnit.DAYS), StorageResourceType.IMAGE);
        cleanupTempFiles(now.minus(1, ChronoUnit.DAYS), StorageResourceType.VIDEO);
    }

    private void cleanupExpiredPostedVideos(Instant now) {
        int retentionDays = props.storage() != null && props.storage().retentionDays() > 0
                ? props.storage().retentionDays()
                : 2;
        Instant cutoff = now.minus(retentionDays, ChronoUnit.DAYS);

        List<VideoEntity> expired = videoRepository.findByStatusAndPostedAtBeforeAndVideoDeletedAtIsNull(
                VideoStatus.POSTED,
                cutoff
        );

        for (VideoEntity video : expired) {
            try {
                // Delete only the video object (never products/ image); invalidate CDN cache for Cloudinary.
                storageService.delete(video.getStorageKey(), StorageResourceType.VIDEO, true);
                video.setVideoDeletedAt(now);
                videoRepository.save(video);
            } catch (Exception ex) {
                log.warn("Failed to delete expired video {} from storage: {}", video.getId(), ex.getMessage());
            }
        }
    }

    private void cleanupTempFiles(Instant cutoff, StorageResourceType resourceType) {
        try {
            List<StorageObjectSummary> oldTemp = storageService.listOlderThan("tmp", cutoff, resourceType);
            for (StorageObjectSummary obj : oldTemp) {
                try {
                    storageService.delete(obj.storageKey(), resourceType, true);
                } catch (Exception ex) {
                    log.warn("Failed to delete old tmp object {}: {}", obj.storageKey(), ex.getMessage());
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to list old tmp/{} objects: {}", resourceType, ex.getMessage());
        }
    }
}
