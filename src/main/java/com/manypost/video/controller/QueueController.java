package com.manypost.video.controller;

import com.manypost.video.dto.ReorderQueueRequest;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.service.VideoService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/queue")
public class QueueController {

    private final VideoService videoService;

    public QueueController(VideoService videoService) {
        this.videoService = videoService;
    }

    @PutMapping("/order")
    public List<VideoResponse> reorderQueue(@Valid @RequestBody ReorderQueueRequest request) {
        return videoService.reorderQueue(request.orderedIds());
    }
}
