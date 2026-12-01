package com.manypost.posting.controller;

import com.manypost.common.dto.PageResponse;
import com.manypost.posting.dto.PostResponse;
import com.manypost.posting.dto.RunNowResponse;
import com.manypost.posting.service.PublishingService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class PostingController {

    private final PublishingService publishingService;

    public PostingController(PublishingService publishingService) {
        this.publishingService = publishingService;
    }

    @PostMapping("/posting/run-now")
    public RunNowResponse runNow() {
        return publishingService.publishNow();
    }

    @GetMapping("/posts")
    public PageResponse<PostResponse> listPosts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return publishingService.listPosts(page, size);
    }

    @PostMapping("/posts/{id}/retry")
    public PostResponse retryPost(@PathVariable UUID id) {
        return publishingService.retryPost(id);
    }
}
