package com.manypost.product.dto;

import java.math.BigDecimal;

public record UpdateDraftRequest(
        String productName,
        String category,
        String gender,
        String description,
        String affiliateLink,
        String note,
        BigDecimal imageSecond,
        String igCaption,
        String fbCaption,
        String ytTitle,
        String ytDescription
) {
    public UpdateDraftRequest(
            String productName,
            String category,
            String gender,
            String description,
            String affiliateLink,
            String note,
            BigDecimal imageSecond
    ) {
        this(productName, category, gender, description, affiliateLink, note, imageSecond, null, null, null, null);
    }
}
