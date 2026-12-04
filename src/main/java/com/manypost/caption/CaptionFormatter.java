package com.manypost.caption;

import com.manypost.settings.entity.SettingsEntity;
import com.manypost.video.entity.VideoEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.util.StringUtils;

final class CaptionFormatter {

    static final int INSTAGRAM_MAX_LEN = 2200;
    static final int YOUTUBE_TITLE_MAX_LEN = 100;
    static final int YOUTUBE_MAX_TAGS = 5;
    static final int MIN_HASHTAGS = 3;
    static final int MAX_HASHTAGS = 5;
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
        String tagLine = formatHashtags(hashtags, MIN_HASHTAGS, MAX_HASHTAGS, video, false);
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
        String tagLine = formatHashtags(hashtags, MIN_HASHTAGS, MAX_HASHTAGS, video, true);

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
        String productName = safeLine(video != null ? video.getProductName() : null);

        List<String> headerParts = new ArrayList<>();
        if (StringUtils.hasText(productName)
                && !cleanCaption.toLowerCase().startsWith(productName.toLowerCase())
                && !cleanCaption.startsWith("✨")) {
            headerParts.add("✨ " + productName + " ❤️😊");
        }
        if (StringUtils.hasText(cleanCaption)) {
            if (headerParts.isEmpty() && !cleanCaption.contains("❤️") && !cleanCaption.contains("😊")) {
                headerParts.add("❤️ " + cleanCaption + " 😊");
            } else {
                headerParts.add(cleanCaption);
            }
        }
        String header = String.join("\n\n", headerParts);

        String targetUrl = resolveTargetUrl(video);
        String mentions = buildSocialMentions(header, settings.getBrandHandle());
        String tagLine = formatHashtags(hashtags, MIN_HASHTAGS, MAX_HASHTAGS, video, false);

        StringBuilder sb = new StringBuilder();
        if (!headerParts.isEmpty()) {
            sb.append(headerParts.getFirst());
            if (StringUtils.hasText(mentions)) {
                sb.append("\n\n✨ With: ").append(mentions);
            }
            for (int i = 1; i < headerParts.size(); i++) {
                sb.append("\n\n").append(headerParts.get(i));
            }
            sb.append("\n\n");
        } else if (StringUtils.hasText(mentions)) {
            sb.append("✨ With: ").append(mentions).append("\n\n");
        }
        if (StringUtils.hasText(targetUrl)) {
            sb.append("🔗 Shop now: ").append(targetUrl).append("\n");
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
            VideoEntity video,
            boolean includeShorts) {
        Map<String, String> tagsByLower = new LinkedHashMap<>();
        boolean rawHasShorts = raw != null && raw.stream()
                .filter(StringUtils::hasText)
                .anyMatch(item -> "#shorts".equalsIgnoreCase(normalizeHashtagToken(item)));
        int rawLimit = includeShorts && !rawHasShorts ? Math.max(0, maxCount - 1) : maxCount;

        if (raw != null) {
            for (String item : raw) {
                if (tagsByLower.size() >= rawLimit) {
                    break;
                }
                addHashtagToken(tagsByLower, item, rawLimit);
            }
        }

        if (includeShorts && !tagsByLower.containsKey("#shorts") && tagsByLower.size() < maxCount) {
            tagsByLower.put("#shorts", "#Shorts");
        }

        if (video != null && tagsByLower.size() < minCount) {
            addDerivedHashtag(tagsByLower, video.getProductName(), maxCount);
        }
        if (video != null && tagsByLower.size() < minCount) {
            addDerivedHashtag(tagsByLower, video.getCategory(), maxCount);
        }

        List<String> relevantDefaults = buildRelevantDefaults(video);
        for (String def : relevantDefaults) {
            if (tagsByLower.size() >= minCount || tagsByLower.size() >= maxCount) {
                break;
            }
            addHashtagToken(tagsByLower, def, maxCount);
        }
        return String.join(" ", tagsByLower.values());
    }

    private static List<String> buildRelevantDefaults(VideoEntity video) {
        return List.of(
                "#MeeshoFinds",
                genderHashtag(video),
                "#DailyWear",
                "#NexoraCollections"
        );
    }

    static String genderHashtag(VideoEntity video) {
        String gender = video != null && video.getGender() != null ? video.getGender().trim().toLowerCase() : "";
        return switch (gender) {
            case "women", "woman", "female" -> "#WomensFashion";
            case "men", "man", "male" -> "#MensFashion";
            case "kids", "kid" -> "#KidsFashion";
            default -> "#FashionFinds";
        };
    }

    private static void addDerivedHashtag(Map<String, String> tagsByLower, String source, int maxCount) {
        if (!StringUtils.hasText(source) || tagsByLower.size() >= maxCount) {
            return;
        }
        String sanitized = source.trim().replaceAll("['’]s\\b", "");
        StringBuilder camel = new StringBuilder("#");
        for (String token : sanitized.split("[^A-Za-z0-9]+")) {
            if (!token.isEmpty()) {
                camel.append(Character.toUpperCase(token.charAt(0)));
                if (token.length() > 1) {
                    camel.append(token.substring(1));
                }
            }
        }
        String candidate = camel.toString();
        if (candidate.length() > 2 && candidate.length() <= 24 && !"#ad".equalsIgnoreCase(candidate)) {
            tagsByLower.putIfAbsent(candidate.toLowerCase(), candidate);
        }
    }

    private static void addHashtagToken(Map<String, String> tagsByLower, String item, int maxCount) {
        if (!StringUtils.hasText(item) || tagsByLower.size() >= maxCount) {
            return;
        }
        String clean = normalizeHashtagToken(item);
        if (clean.length() > 2
                && clean.length() <= 24
                && !clean.matches("^#\\d+$")
                && !"#ad".equalsIgnoreCase(clean)) {
            tagsByLower.putIfAbsent(clean.toLowerCase(), clean);
        }
    }

    private static String normalizeHashtagToken(String item) {
        String clean = item.trim()
                .replaceAll("['’]s\\b", "")
                .replaceAll("[^A-Za-z0-9_#]+", "");
        return clean.startsWith("#") ? clean : "#" + clean;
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
