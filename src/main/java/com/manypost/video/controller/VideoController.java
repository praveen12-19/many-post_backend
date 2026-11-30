package com.manypost.video.controller;

import com.manypost.video.dto.RegisterVideoRequest;
import com.manypost.video.dto.UploadSignatureRequest;
import com.manypost.video.dto.UploadSignatureResponse;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.service.VideoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private final VideoService videoService;

    public VideoController(VideoService videoService) {
        this.videoService = videoService;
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
}
