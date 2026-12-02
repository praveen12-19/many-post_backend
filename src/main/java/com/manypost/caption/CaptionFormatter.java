package com.manypost.caption;

import com.manypost.settings.entity.SettingsEntity;
import com.manypost.video.entity.VideoEntity;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.util.StringUtils;

final class CaptionFormatter {

    static final int INSTAGRAM_MAX_LEN = 2200;
    static final int YOUTUBE_TITLE_MAX_LEN = 100;
    static final int YOUTUBE_MAX_TAGS = 5;
    static final String DISCLOSURE = "Affiliate link · #ad";
    static final List<String> MEESHO_PARTNER_HANDLES = List.of("@meeshoapp", "@meeshocreatorclub");

    private CaptionFormatter() {
    }

    static String resolveTargetUrl(VideoEntity video) {
        if (StringUtils.hasText(video.getWebsiteProductUrl())) {
            return video.getWebsiteProductUrl().trim();
        }
        return video.getAffiliateLink() != null ? video.getAffiliateLink().trim() : "";
    }

    static String normalizeHandle(String rawHandle) {
        if (!StringUtils.hasText(rawHandle)) {
            return "";
        }
        String trimmed = rawHandle.trim();
        return trimmed.startsWith("@") ? trimmed : "@" + trimmed;
    }

    static GeneratedCaption formatInstagram(
            String hook,
            String body,
            List<String> hashtags,
            VideoEntity video,
            SettingsEntity settings) {
        String cleanHook = safeLine(hook);
        String cleanBody = safeLine(body);
        String productName = safeLine(video != null ? video.getProductName() : null);

        List<String> headerParts = new ArrayList<>();
        if (StringUtils.hasText(productName)) {
            headerParts.add("✨ " + productName + " ❤️😊");
        }
        headerParts.add("🔗 Follow and Comment \"Link\" to get the Product Link");
        String copyText = StringUtils.hasText(cleanHook) && StringUtils.hasText(cleanBody)
                ? cleanHook + "\n\n" + cleanBody
                : (StringUtils.hasText(cleanHook) ? cleanHook : cleanBody);
        if (StringUtils.hasText(copyText)) {
            headerParts.add(copyText);
        }
        String header = String.join("\n\n", headerParts);

        String targetUrl = resolveTargetUrl(video);
        String tagLine = formatHashtags(hashtags, 5, 10, settings.getBrandHandle(), video);
        String mentions = buildSocialMentions(header, settings.getBrandHandle());

        List<String> footerLines = new ArrayList<>();
        if (StringUtils.hasText(targetUrl)) {
            footerLines.add("🔗 Link in bio to shop! 😊");
        }
        if (StringUtils.hasText(mentions)) {
            footerLines.add("✨ Featured: " + mentions);
        }
        if (StringUtils.hasText(targetUrl)) {
            footerLines.add(DISCLOSURE);
        }
        String footer = String.join("\n", footerLines);
        if (StringUtils.hasText(tagLine)) {
            footer = footer.isEmpty() ? tagLine : footer + "\n\n" + tagLine;
        }

        String combined = truncateWithFooter(header, footer, INSTAGRAM_MAX_LEN);
        return new GeneratedCaption(null, combined, List.of());
    }

    static GeneratedCaption formatYouTube(
            String rawTitle,
            String rawDescription,
            List<String> rawTags,
            List<String> hashtags,
            VideoEntity video,
            SettingsEntity settings) {
        String title = buildYouTubeTitle(rawTitle, video.getProductName());
        String targetUrl = resolveTargetUrl(video);
        String handle = normalizeHandle(settings.getBrandHandle());
        String tagLine = formatHashtags(hashtags, 5, 8, settings.getBrandHandle(), video);

        String aboutText = StringUtils.hasText(rawDescription)
                ? rawDescription.trim()
                : (video != null && StringUtils.hasText(video.getDescription()) ? video.getDescription().trim() : "");

        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(aboutText)) {
            sb.append("❤️ ").append(aboutText).append(" 😊\n\n");
        }
        sb.append("🔔 Subscribe to our channel for more collection videos! ✨\n\n");
        if (StringUtils.hasText(targetUrl)) {
            sb.append("🔗 Shop here: ").append(targetUrl).append("\n");
        }
        if (StringUtils.hasText(handle)) {
            sb.append("✨ Source: ").append(handle).append("\n");
        }
        if (StringUtils.hasText(targetUrl)) {
            sb.append(DISCLOSURE);
        }
        if (StringUtils.hasText(tagLine)) {
            sb.append("\n\n").append(tagLine);
        }

        List<String> cleanTags = normalizeTags(rawTags, YOUTUBE_MAX_TAGS);
        return new GeneratedCaption(title, sb.toString().trim(), cleanTags);
    }

    static GeneratedCaption formatFacebook(
            String rawCaption,
            List<String> hashtags,
            VideoEntity video,
            SettingsEntity settings) {
        String cleanCaption = safeLine(rawCaption);
        String targetUrl = resolveTargetUrl(video);
        String mentions = buildSocialMentions(cleanCaption, settings.getBrandHandle());
        String tagLine = formatHashtags(hashtags, 3, 6, settings.getBrandHandle(), video);

        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(cleanCaption)) {
            sb.append("❤️ ").append(cleanCaption).append(" 😊\n\n");
        }
        if (StringUtils.hasText(targetUrl)) {
            sb.append("🔗 Shop now: ").append(targetUrl).append("\n");
        }
        if (StringUtils.hasText(mentions)) {
            sb.append("✨ Brand: ").append(mentions).append("\n");
        }
        if (StringUtils.hasText(targetUrl)) {
            sb.append(DISCLOSURE);
        }
        if (StringUtils.hasText(tagLine)) {
            sb.append("\n\n").append(tagLine);
        }
        return new GeneratedCaption(null, sb.toString().trim(), List.of());
    }

    private static String buildSocialMentions(String headerText, String rawBrandHandle) {
        String lowerHeader = headerText != null ? headerText.toLowerCase() : "";
        Set<String> mentions = new LinkedHashSet<>();

        String brand = normalizeHandle(rawBrandHandle);
        if (StringUtils.hasText(brand) && !lowerHeader.contains(brand.toLowerCase())) {
            mentions.add(brand);
        }
        for (String partner : MEESHO_PARTNER_HANDLES) {
            if (!lowerHeader.contains(partner.toLowerCase())) {
                mentions.add(partner);
            }
        }
        return String.join(" ", mentions);
    }

    static String buildYouTubeTitle(String rawTitle, String fallbackProductName) {
        String base = StringUtils.hasText(rawTitle)
                ? rawTitle.trim()
                : (StringUtils.hasText(fallbackProductName) ? fallbackProductName.trim() : "Trending Find");
        base = base.replaceAll("https?://\\S+", "").trim();
        if (!base.toLowerCase().contains("#shorts")) {
            String suffix = " #Shorts";
            int maxBase = YOUTUBE_TITLE_MAX_LEN - suffix.length();
            if (base.length() > maxBase) {
                base = base.substring(0, maxBase).trim();
            }
            return base + suffix;
        }
        if (base.length() > YOUTUBE_TITLE_MAX_LEN) {
            int idx = base.toLowerCase().indexOf("#shorts");
            if (idx + 7 > YOUTUBE_TITLE_MAX_LEN) {
                String stripped = base.replaceAll("(?i)#shorts", "").trim();
                int maxBase = YOUTUBE_TITLE_MAX_LEN - 8;
                return (stripped.length() > maxBase ? stripped.substring(0, maxBase).trim() : stripped) + " #Shorts";
            }
            return base.substring(0, YOUTUBE_TITLE_MAX_LEN).trim();
        }
        return base;
    }

    private static List<String> normalizeTags(List<String> rawTags, int max) {
        Set<String> tags = new LinkedHashSet<>();
        if (rawTags != null) {
            for (String t : rawTags) {
                if (StringUtils.hasText(t)) {
                    String clean = t.trim().replaceFirst("^#+", "");
                    if (!clean.isEmpty()) {
                        tags.add(clean);
                    }
                }
                if (tags.size() >= max)
                    break;
            }
        }
        return new ArrayList<>(tags);
    }

    private static String formatHashtags(
            List<String> raw,
            int minCount,
            int maxCount,
            String brandHandle,
            VideoEntity video) {
        Set<String> tags = new LinkedHashSet<>();
        if (video != null) {
            addDerivedHashtag(tags, video.getCategory(), maxCount);
            if (StringUtils.hasText(video.getGender()) && StringUtils.hasText(video.getCategory())) {
                addDerivedHashtag(tags, video.getGender() + video.getCategory(), maxCount);
            } else {
                addDerivedHashtag(tags, video.getGender(), maxCount);
            }
            if (StringUtils.hasText(video.getProductName())) {
                addDerivedHashtag(tags, video.getProductName(), maxCount);
            }
        }
        if (raw != null) {
            for (String item : raw) {
                if (tags.size() >= maxCount)
                    break;
                addHashtagToken(tags, item, maxCount);
            }
        }
        List<String> defaults = List.of("#NexoraCollections", "#MeeshoFinds", "#TrendingNow", "#StyleInspo",
                "#FashionFinds");
        for (String def : defaults) {
            if (tags.size() >= minCount || tags.size() >= maxCount)
                break;
            tags.add(def);
        }
        return String.join(" ", tags);
    }

    private static void addDerivedHashtag(Set<String> tags, String source, int maxCount) {
        if (!StringUtils.hasText(source) || tags.size() >= maxCount) {
            return;
        }
        StringBuilder camel = new StringBuilder("#");
        for (String token : source.trim().split("[^A-Za-z0-9]+")) {
            if (!token.isEmpty()) {
                camel.append(Character.toUpperCase(token.charAt(0)));
                if (token.length() > 1) {
                    camel.append(token.substring(1));
                }
            }
        }
        if (camel.length() > 2 && camel.length() <= 30) {
            tags.add(camel.toString());
        }
    }

    private static void addHashtagToken(Set<String> tags, String item, int maxCount) {
        if (!StringUtils.hasText(item) || tags.size() >= maxCount) {
            return;
        }
        String clean = item.trim().replaceAll("[^A-Za-z0-9_#]+", "");
        if (!clean.startsWith("#")) {
            clean = "#" + clean;
        }
        if (clean.length() > 1) {
            tags.add(clean);
        }
    }

    private static String safeLine(String raw) {
        if (!StringUtils.hasText(raw))
            return "";
        return raw.replaceAll("https?://\\S+", "").trim();
    }

    private static String truncateWithFooter(String header, String footer, int maxLen) {
        String sep = StringUtils.hasText(header) ? "\n\n" : "";
        int allowedHeader = maxLen - footer.length() - sep.length();
        if (allowedHeader <= 0) {
            return footer.length() > maxLen ? footer.substring(0, maxLen) : footer;
        }
        String clippedHeader = header.length() > allowedHeader
                ? header.substring(0, Math.max(0, allowedHeader - 3)).trim() + "..."
                : header;
        return StringUtils.hasText(clippedHeader) ? clippedHeader + sep + footer : footer;
    }
}
