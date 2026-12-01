package com.manypost.media;

import java.math.BigDecimal;

public record VideoProbeResult(
        BigDecimal durationSec,
        int width,
        int height,
        long fileSizeBytes
) {}
