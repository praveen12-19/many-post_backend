package com.manypost.storage;

import com.manypost.common.config.AppProperties;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Configuration
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "r2")
public class R2Config {

    @Bean
    public S3Client r2S3Client(AppProperties props) {
        AppProperties.Storage.R2 r2 = props.storage().r2();
        return S3Client.builder()
                .endpointOverride(URI.create(endpointFor(r2.accountId())))
                .region(Region.of("auto"))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(r2.accessKey(), r2.secretKey())))
                .build();
    }

    @Bean
    public S3Presigner r2S3Presigner(AppProperties props) {
        AppProperties.Storage.R2 r2 = props.storage().r2();
        return S3Presigner.builder()
                .endpointOverride(URI.create(endpointFor(r2.accountId())))
                .region(Region.of("auto"))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(r2.accessKey(), r2.secretKey())))
                .build();
    }

    private String endpointFor(String accountId) {
        return "https://" + accountId.trim() + ".r2.cloudflarestorage.com";
    }
}
