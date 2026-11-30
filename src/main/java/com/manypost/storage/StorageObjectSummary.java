package com.manypost.storage;

import java.time.Instant;

public record StorageObjectSummary(
        String storageKey,
        Instant createdAt
) {}
