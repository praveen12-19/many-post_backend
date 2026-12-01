package com.manypost.product.dto;

import java.math.BigDecimal;

public record UpdateDraftRequest(
        String productName,
        String category,
        String gender,
        String description,
        String affiliateLink,
        String note,
        BigDecimal imageSecond
) {}
