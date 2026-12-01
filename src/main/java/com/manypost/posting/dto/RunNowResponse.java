package com.manypost.posting.dto;

import com.manypost.common.domain.VideoStatus;
import java.util.List;
import java.util.UUID;

public record RunNowResponse(
        UUID videoId,
        VideoStatus videoStatus,
        String message,
        List<PostResponse> posts
) {}
