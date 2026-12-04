package com.manypost.caption;

import com.manypost.common.domain.Platform;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.video.entity.VideoEntity;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class TemplateCaptionService implements CaptionService {

    @Override
    public GeneratedCaption generate(VideoEntity video, Platform platform, SettingsEntity settings) {
        String name = StringUtils.hasText(video.getProductName()) ? video.getProductName().trim() : "Featured Find";
        String desc = StringUtils.hasText(video.getDescription())
                ? video.getDescription().trim()
                : "Check out this new pick from Nexora Collections.";

        List<String> baseTags = new java.util.ArrayList<>();
        if (StringUtils.hasText(video.getProductName())) {
            String compactProduct = video.getProductName().trim().replaceAll("[^A-Za-z0-9]+", "");
            if (compactProduct.length() > 2 && compactProduct.length() <= 23) {
                baseTags.add("#" + compactProduct);
            }
        }
        if (StringUtils.hasText(video.getCategory())) {
            baseTags.add(video.getCategory().trim());
        }
        baseTags.add("#MeeshoFinds");
        baseTags.add(CaptionFormatter.genderHashtag(video));

        List<String> ytTags = new java.util.ArrayList<>(baseTags);
        ytTags.add("#Shorts");

        return switch (platform) {
            case INSTAGRAM -> CaptionFormatter.formatInstagram(
                    "New favourite alert! ✨",
                    desc,
                    baseTags,
                    video,
                    settings
            );
            case YOUTUBE -> CaptionFormatter.formatYouTube(
                    "✨ " + name + " ❤️",
                    desc,
                    List.of("Nexora Collections", "Meesho Finds", name, "Shorts"),
                    ytTags,
                    video,
                    settings
            );
            case FACEBOOK -> CaptionFormatter.formatFacebook(
                    "New favourite pick for your wardrobe! ✨\n\n" + desc,
                    baseTags,
                    video,
                    settings
            );
        };
    }
}
