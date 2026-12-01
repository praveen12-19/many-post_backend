package com.manypost.product.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.caption.TemplateCaptionService;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.video.entity.VideoEntity;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProductDraftServiceTest {

    private PromptTemplateLoader loader;
    private SettingsEntity settings;

    @BeforeEach
    void setUp() {
        loader = new PromptTemplateLoader();
        loader.loadAll();
        settings = new SettingsEntity();
        settings.setCategories(List.of("Kurtis", "Sarees"));
        settings.setGenders(List.of("Women", "Men", "Unisex"));
    }

    @Test
    void generateDraft_normalizesAllowedValuesAndClearsReviewFlag() {
        VideoEntity video = new VideoEntity();
        video.setId(UUID.randomUUID());

        ProductDraftService service = new ProductDraftService(
                (prompt, imgs) -> """
                        {
                          "productName": "Floral Anarkali Kurti",
                          "category": "kurtis",
                          "gender": "women",
                          "description": "Soft floral print kurti shown in video. Ideal for casual wear."
                        }
                        """,
                loader,
                new ObjectMapper()
        );

        service.generateDraft(video, List.of(), settings);

        assertEquals("Floral Anarkali Kurti", video.getProductName());
        assertEquals("Kurtis", video.getCategory());
        assertEquals("Women", video.getGender());
        assertFalse(video.isNeedsReview());
    }

    @Test
    void generateDraft_flagsNeedsReviewWhenCategoryOrAiFails() {
        VideoEntity invalidCatVideo = new VideoEntity();
        invalidCatVideo.setId(UUID.randomUUID());

        ProductDraftService badValueService = new ProductDraftService(
                (prompt, imgs) -> """
                        {
                          "productName": "Watch",
                          "category": "Electronics",
                          "gender": "Aliens",
                          "description": "A watch."
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        badValueService.generateDraft(invalidCatVideo, List.of(), settings);

        assertNull(invalidCatVideo.getCategory());
        assertNull(invalidCatVideo.getGender());
        assertTrue(invalidCatVideo.isNeedsReview());

        VideoEntity failingVideo = new VideoEntity();
        failingVideo.setId(UUID.randomUUID());
        ProductDraftService throwingService = new ProductDraftService(
                (prompt, imgs) -> {
                    throw new RuntimeException("Gemini unavailable");
                },
                loader,
                new ObjectMapper()
        );
        throwingService.generateDraft(failingVideo, List.of(), settings);
        assertTrue(failingVideo.isNeedsReview());
    }

    @Test
    void generateDraft_populatesPlatformCaptionsWhenCaptionServiceConfigured() {
        VideoEntity video = new VideoEntity();
        video.setId(UUID.randomUUID());
        video.setAffiliateLink("https://meesho.com/item/123");

        ProductDraftService service = new ProductDraftService(
                (prompt, imgs) -> """
                        {
                          "productName": "Pink Kurti Set",
                          "category": "Kurtis",
                          "gender": "Women",
                          "description": "Stylish pink kurti set shown in the clip."
                        }
                        """,
                loader,
                new ObjectMapper(),
                new TemplateCaptionService()
        );

        service.generateDraft(video, List.of(), settings);

        assertTrue(video.getIgCaption() != null && video.getIgCaption().contains("Pink Kurti Set"));
        assertTrue(video.getFbCaption() != null && video.getFbCaption().contains("Pink Kurti Set"));
        assertTrue(video.getYtTitle() != null && video.getYtTitle().contains("#Shorts"));
        assertTrue(video.getYtDescription() != null && video.getYtDescription().contains("https://meesho.com/item/123"));
    }
}
