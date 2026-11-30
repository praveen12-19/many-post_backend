package com.manypost.storage;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.manypost.common.config.AppProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "cloudinary", matchIfMissing = true)
public class CloudinaryConfig {

    @Bean
    public Cloudinary cloudinary(AppProperties props) {
        AppProperties.Storage.Cloudinary cfg = props.storage() != null ? props.storage().cloudinary() : null;
        String cloudName = cfg != null ? cfg.cloudName() : "";
        String apiKey = cfg != null ? cfg.apiKey() : "";
        String apiSecret = cfg != null ? cfg.apiSecret() : "";
        return new Cloudinary(ObjectUtils.asMap(
                "cloud_name", cloudName,
                "api_key", apiKey,
                "api_secret", apiSecret,
                "secure", true,
                "analytics", false
        ));
    }
}
