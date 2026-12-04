package com.manypost.caption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.ai.PromptTemplateLoader;
import com.manypost.common.domain.Platform;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.service.Notifier;
import com.manypost.video.entity.VideoEntity;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CaptionServiceTest {

    private PromptTemplateLoader loader;
    private SettingsEntity settings;
    private VideoEntity video;

    @BeforeEach
    void setUp() {
        loader = new PromptTemplateLoader();
        loader.loadAll();

        settings = new SettingsEntity();
        settings.setBrandHandle("meesho");
        settings.setCaptionLanguage("en");

        video = new VideoEntity();
        video.setProductName("Cotton Kurti Set");
        video.setCategory("Kurtis");
        video.setGender("Women");
        video.setDescription("Printed everyday kurti set.");
        video.setAffiliateLink("https://meesho.com/kurti-123");
    }

    @Test
    void instagramCaption_containsLinkInBioBrandAndDisclosure_andNeverRawUrl() {
        GeminiCaptionService gemini = new GeminiCaptionService(
                (p, imgs) -> """
                        {
                          "hook": "Effortless style! https://spam.example.com",
                          "body": "Great pick for daily wear from @meeshoapp!",
                          "hashtags": ["kurti", "fashion", "ootd", "ethnic", "meesho"]
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        CompositeCaptionService service = new CompositeCaptionService(gemini, new TemplateCaptionService());

        GeneratedCaption cap = service.generate(video, Platform.INSTAGRAM, settings);
        assertTrue(cap.body().contains("Cotton Kurti Set"));
        assertTrue(cap.body().contains("Follow and Comment \"Link\" to get the Product Link"));
        assertTrue(cap.body().indexOf("Follow and Comment \"Link\" to get the Product Link") > cap.body().indexOf("Cotton Kurti Set"));
        String lastLine = cap.body().substring(cap.body().lastIndexOf('\n') + 1).trim();
        assertEquals(5, lastLine.split("\\s+").length);
        assertTrue(lastLine.contains("#kurti"));
        assertFalse(lastLine.contains("#CottonKurtiSet"));
        assertTrue(cap.body().contains("❤️"));
        assertTrue(cap.body().contains("😊"));
        assertTrue(cap.body().contains("🔗"));
        assertTrue(cap.body().contains("Link in bio"));
        assertTrue(cap.body().contains("@meesho"));
        assertTrue(cap.body().contains("@meeshoapp"));
        assertTrue(cap.body().contains("@meeshocreatorclub"));
        assertEquals(1, cap.body().split("@meeshoapp", -1).length - 1);
        assertTrue(cap.body().contains("Affiliate link"));
        assertFalse(cap.body().contains("https://"));
        assertTrue(cap.body().length() <= 2200);
    }

    @Test
    void facebookCaption_isSimpleScannableWithProductHeaderAndPartnerMentions() {
        GeminiCaptionService gemini = new GeminiCaptionService(
                (p, imgs) -> """
                        {
                          "caption": "Effortless everyday look you'll love! ✨\\nSoft printed pick on @meeshoapp with @meeshocreatorclub 💕",
                          "hashtags": ["kurti", "fashion", "ootd", "meesho", "dailywear", "extra"]
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        CompositeCaptionService service = new CompositeCaptionService(gemini, new TemplateCaptionService());

        GeneratedCaption cap = service.generate(video, Platform.FACEBOOK, settings);
        assertTrue(cap.body().startsWith("✨ Cotton Kurti Set ❤️😊"));
        assertTrue(cap.body().contains("Effortless everyday look you'll love! ✨"));
        assertTrue(cap.body().contains("@meesho"));
        assertTrue(cap.body().contains("@meeshoapp"));
        assertTrue(cap.body().contains("@meeshocreatorclub"));
        assertEquals(1, cap.body().split("@meeshoapp", -1).length - 1);
        assertEquals(1, cap.body().split("@meeshocreatorclub", -1).length - 1);
        assertTrue(cap.body().contains("Shop now: https://meesho.com/kurti-123"));
        assertTrue(cap.body().contains("Affiliate link"));
        String lastLine = cap.body().substring(cap.body().lastIndexOf('\n') + 1).trim();
        assertEquals(5, lastLine.split("\\s+").length);
    }

    @Test
    void facebookCaption_placesBrandTagsAboveFoldWhenBodyOmitsMentions() {
        GeminiCaptionService gemini = new GeminiCaptionService(
                (p, imgs) -> """
                        {
                          "caption": "Effortless everyday style! ✨\\nSoft cotton pick for daily comfort ❤️",
                          "hashtags": ["kurti", "fashion", "ootd", "meesho", "dailywear"]
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        CompositeCaptionService service = new CompositeCaptionService(gemini, new TemplateCaptionService());

        GeneratedCaption cap = service.generate(video, Platform.FACEBOOK, settings);
        assertTrue(cap.body().contains("✨ With: @meesho @meeshoapp @meeshocreatorclub"));
        assertTrue(cap.body().indexOf("✨ With:") < cap.body().indexOf("Effortless everyday style!"));
    }

    @Test
    void youtubeCaption_usesWebsiteProductUrlWhenPresentAndIncludesShorts() {
        video.setWebsiteProductUrl("https://nexora-collection.vercel.app/products/cotton-kurti");
        GeminiCaptionService gemini = new GeminiCaptionService(
                (p, imgs) -> """
                        {
                          "title": "Stunning Everyday Cotton Kurti Set",
                          "description": "See this printed kurti set in action.",
                          "tags": ["t1", "t2", "t3", "t4", "t5", "t6"],
                          "hashtags": ["Kurti", "Meesho", "Shorts"]
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        CompositeCaptionService service = new CompositeCaptionService(gemini, new TemplateCaptionService());

        GeneratedCaption cap = service.generate(video, Platform.YOUTUBE, settings);
        assertTrue(cap.title().contains("#Shorts"));
        assertTrue(cap.title().length() <= 100);
        assertEquals(5, cap.tags().size());
        assertTrue(cap.body().contains("See this printed kurti set in action."));
        assertTrue(cap.body().contains("Subscribe to our channel for more collection videos"));
        String ytLastLine = cap.body().substring(cap.body().lastIndexOf('\n') + 1).trim();
        assertEquals(3, ytLastLine.split("\\s+").length);
        assertTrue(ytLastLine.contains("#Kurti"));
        assertTrue(ytLastLine.contains("#Meesho"));
        assertTrue(ytLastLine.contains("#Shorts"));
        assertTrue(cap.body().contains("https://nexora-collection.vercel.app/products/cotton-kurti"));
        assertFalse(cap.body().contains("https://meesho.com/kurti-123"));
        assertTrue(cap.body().contains("@meesho"));
        assertFalse(cap.body().contains("@meeshoapp"));
        assertFalse(cap.body().contains("@meeshocreatorclub"));
    }

    @Test
    void compositeCaption_fallsBackToTemplateWhenGeminiFails() {
        GeminiCaptionService failingGemini = new GeminiCaptionService(
                (p, imgs) -> {
                    throw new RuntimeException("429 rate limited");
                },
                loader,
                new ObjectMapper()
        );
        CompositeCaptionService service = new CompositeCaptionService(failingGemini, new TemplateCaptionService());

        GeneratedCaption fbCap = service.generate(video, Platform.FACEBOOK, settings);
        assertTrue(fbCap.body().startsWith("✨ Cotton Kurti Set ❤️😊"));
        assertTrue(fbCap.body().contains("https://meesho.com/kurti-123"));
        assertTrue(fbCap.body().contains("@meesho"));
        assertTrue(fbCap.body().contains("@meeshoapp"));
        assertTrue(fbCap.body().contains("@meeshocreatorclub"));
        assertTrue(fbCap.body().contains("Affiliate link"));
        assertTrue(fbCap.body().contains("❤️"));
        assertTrue(fbCap.body().contains("😊"));
        assertTrue(fbCap.body().contains("🔗"));
        assertTrue(fbCap.body().contains("#Kurtis"));
        String fbLastLine = fbCap.body().substring(fbCap.body().lastIndexOf('\n') + 1).trim();
        int fbTagCount = fbLastLine.split("\\s+").length;
        assertTrue(fbTagCount >= 3 && fbTagCount <= 5);

        GeneratedCaption ytCap = service.generate(video, Platform.YOUTUBE, settings);
        String ytLastLine = ytCap.body().substring(ytCap.body().lastIndexOf('\n') + 1).trim();
        int ytTagCount = ytLastLine.split("\\s+").length;
        assertTrue(ytTagCount >= 3 && ytTagCount <= 5);
        assertTrue(ytLastLine.contains("#Shorts"));
        assertTrue(ytCap.title().contains("#Shorts"));
        assertTrue(ytCap.body().contains("❤️"));
        assertTrue(ytCap.body().contains("😊"));
        assertTrue(ytCap.body().contains("🔗"));
        assertFalse(ytCap.body().contains("@meeshoapp"));
        assertFalse(ytCap.body().contains("@meeshocreatorclub"));
    }

    @Test
    void blankAffiliateLink_omitsShopAndDisclosureLinesInCaptions() {
        video.setAffiliateLink("");
        CompositeCaptionService service = new CompositeCaptionService(
                new GeminiCaptionService((p, imgs) -> { throw new RuntimeException("skip"); }, loader, new ObjectMapper()),
                new TemplateCaptionService()
        );

        GeneratedCaption ig = service.generate(video, Platform.INSTAGRAM, settings);
        assertFalse(ig.body().contains("Link in bio"));
        assertFalse(ig.body().contains("Affiliate link"));
        assertTrue(ig.body().contains("@meeshoapp"));

        GeneratedCaption fb = service.generate(video, Platform.FACEBOOK, settings);
        assertFalse(fb.body().contains("Shop now:"));
        assertFalse(fb.body().contains("Affiliate link"));

        GeneratedCaption yt = service.generate(video, Platform.YOUTUBE, settings);
        assertFalse(yt.body().contains("Shop here:"));
        assertFalse(yt.body().contains("Affiliate link"));
    }

    @Test
    void compositeCaption_sendsTelegramAlertWhenAiFails() {
        List<String> alerts = new ArrayList<>();
        Notifier notifier = new Notifier(new TelegramGateway() {
            @Override public boolean isConfigured() { return true; }
            @Override public String ownerChatId() { return "123"; }
            @Override public void sendMessage(String chatId, String text) { alerts.add(text); }
            @Override public void sendMessageWithKeyboard(String chatId, String text, List<List<InlineButton>> rows) {}
            @Override public void sendPhoto(String chatId, String photoUrl, String caption) {}
            @Override public void sendMediaGroup(String chatId, List<String> photoUrls) {}
            @Override public void answerCallbackQuery(String callbackQueryId, String text) {}
            @Override public void clearInlineKeyboard(String chatId, long messageId) {}
            @Override public List<TelegramUpdate> getUpdates(long offset, int timeoutSeconds) { return List.of(); }
        });

        CompositeCaptionService service = new CompositeCaptionService(
                new GeminiCaptionService((p, imgs) -> { throw new RuntimeException("AI down"); }, loader, new ObjectMapper()),
                new TemplateCaptionService(),
                notifier
        );

        service.generate(video, Platform.INSTAGRAM, settings);
        assertEquals(1, alerts.size());
        assertTrue(alerts.getFirst().contains("AI caption generation failed"));
        assertTrue(alerts.getFirst().contains("INSTAGRAM"));
    }

    @Test
    void hashtagsAcrossAllPlatforms_stayBetween3And5AndStayRelevantToProduct() {
        GeminiCaptionService threeTagGemini = new GeminiCaptionService(
                (p, imgs) -> """
                        {
                          "hook": "Soft cotton comfort!",
                          "body": "Everyday wear with @meeshoapp and @meeshocreatorclub",
                          "caption": "Soft cotton comfort!\\nEveryday wear pick ✨",
                          "title": "Cotton Kurti Set",
                          "description": "Soft printed cotton kurti set.",
                          "tags": ["cotton kurti", "kurti set"],
                          "hashtags": ["CottonKurti", "EthnicWear", "KurtiSet"]
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        CompositeCaptionService threeTagService = new CompositeCaptionService(threeTagGemini, new TemplateCaptionService());

        GeneratedCaption igThree = threeTagService.generate(video, Platform.INSTAGRAM, settings);
        String igLastLine = igThree.body().substring(igThree.body().lastIndexOf('\n') + 1).trim();
        assertEquals("#CottonKurti #EthnicWear #KurtiSet", igLastLine);

        GeneratedCaption fbThree = threeTagService.generate(video, Platform.FACEBOOK, settings);
        String fbLastLine = fbThree.body().substring(fbThree.body().lastIndexOf('\n') + 1).trim();
        assertEquals("#CottonKurti #EthnicWear #KurtiSet", fbLastLine);

        // YouTube keeps 3-5 hashtags and includes #Shorts inside the limit (no 6th hashtag appended later)
        GeneratedCaption ytFour = threeTagService.generate(video, Platform.YOUTUBE, settings);
        String ytLastLine = ytFour.body().substring(ytFour.body().lastIndexOf('\n') + 1).trim();
        String[] ytTokens = ytLastLine.split("\\s+");
        assertEquals(4, ytTokens.length);
        assertTrue(ytLastLine.contains("#Shorts"));

        // Under-supplied hashtags pad with product/category tags to reach minimum 3
        GeminiCaptionService oneTagGemini = new GeminiCaptionService(
                (p, imgs) -> """
                        {
                          "hook": "Soft cotton comfort!",
                          "body": "Everyday wear with @meeshoapp and @meeshocreatorclub",
                          "caption": "Soft cotton comfort!",
                          "hashtags": ["#CottonKurti"]
                        }
                        """,
                loader,
                new ObjectMapper()
        );
        CompositeCaptionService paddedService = new CompositeCaptionService(oneTagGemini, new TemplateCaptionService());
        GeneratedCaption igPadded = paddedService.generate(video, Platform.INSTAGRAM, settings);
        String igPaddedLine = igPadded.body().substring(igPadded.body().lastIndexOf('\n') + 1).trim();
        assertEquals(3, igPaddedLine.split("\\s+").length);
        assertTrue(igPaddedLine.contains("#CottonKurtiSet"));
        assertTrue(igPaddedLine.contains("#Kurtis"));
    }
}
