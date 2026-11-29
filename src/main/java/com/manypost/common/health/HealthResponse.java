package com.manypost.common.health;

import java.time.Instant;

public record HealthResponse(
        String status,
        String database,
        Instant timestamp
) {}
