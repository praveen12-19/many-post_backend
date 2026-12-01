package com.manypost.video.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.UUID;

public record ReorderQueueRequest(
        @NotEmpty(message = "orderedIds cannot be empty")
        List<UUID> orderedIds
) {}
