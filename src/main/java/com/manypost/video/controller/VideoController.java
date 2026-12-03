package com.manypost.video.controller;

import com.manypost.common.domain.VideoStatus;
import com.manypost.common.dto.PageResponse;
import com.manypost.product.dto.ApproveDraftRequest;
import com.manypost.product.dto.UpdateDraftRequest;
import com.manypost.product.service.DraftService;
import com.manypost.stats.dto.VideoAnalyticsResponse;
import com.manypost.stats.service.VideoAnalyticsService;
import com.manypost.video.dto.RegisterVideoRequest;
import com.manypost.video.dto.UploadSignatureRequest;
import com.manypost.video.dto.UploadSignatureResponse;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.service.VideoService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private final VideoService videoService;
    private final VideoAnalyticsService videoAnalyticsService;
    private final DraftService draftService;

    public VideoController(
            VideoService videoService,
            VideoAnalyticsService videoAnalyticsService,
            DraftService draftService
    ) {
        this.videoService = videoService;
        this.videoAnalyticsService = videoAnalyticsService;
        this.draftService = draftService;
    }

    @PostMapping("/upload-signature")
    public UploadSignatureResponse createUploadSignature(
            @RequestBody(required = false) UploadSignatureRequest request
    ) {
        return videoService.createUploadSignature(request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VideoResponse registerVideo(@Valid @RequestBody RegisterVideoRequest request) {
        return videoService.registerVideo(request);
    }

    @GetMapping
    public PageResponse<VideoResponse> listVideos(
            @RequestParam(required = false) VideoStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return videoService.listVideos(status, page, size);
    }

    @GetMapping("/{id}")
    public VideoResponse getVideo(@PathVariable UUID id) {
        return videoService.getVideo(id);
    }

    @GetMapping("/{id}/analytics")
    public VideoAnalyticsResponse getVideoAnalytics(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "false") boolean refresh
    ) {
        return refresh
                ? videoAnalyticsService.getVideoAnalytics(id, true)
                : videoAnalyticsService.loadCachedVideoAnalytics(id);
    }

    @PostMapping("/{id}/skip")
    public VideoResponse skipVideo(@PathVariable UUID id) {
        return videoService.skipVideo(id);
    }

    @org.springframework.web.bind.annotation.PutMapping("/{id}")
    public VideoResponse updateDraft(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateDraftRequest request
    ) {
        return draftService.updateDraft(id, request);
    }

    @PostMapping("/{id}/approve")
    public VideoResponse approveDraft(
            @PathVariable UUID id,
            @RequestBody(required = false) ApproveDraftRequest request
    ) {
        return draftService.approveDraft(id, request);
    }

    @PostMapping("/{id}/reject")
    public VideoResponse rejectDraft(@PathVariable UUID id) {
        return draftService.rejectDraft(id);
    }

    @PostMapping("/{id}/regenerate")
    public VideoResponse regenerateDraft(@PathVariable UUID id) {
        return draftService.regenerateDraft(id);
    }

    @PostMapping("/{id}/regenerate-captions")
    public VideoResponse regenerateCaptions(@PathVariable UUID id) {
        return draftService.regenerateCaptions(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteVideo(@PathVariable UUID id) {
        videoService.deleteVideo(id);
    }
}
