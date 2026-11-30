package com.manypost.storage;

import com.manypost.common.config.AppProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

@Service
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "r2")
public class R2StorageService implements StorageService {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final AppProperties props;

    public R2StorageService(S3Client s3Client, S3Presigner s3Presigner, AppProperties props) {
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
        this.props = props;
    }

    @Override
    public String provider() {
        return "r2";
    }

    @Override
    public DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType) {
        String cleanFolder = folder.replaceAll("^/+|/+$", "");
        String ext = "video/quicktime".equalsIgnoreCase(contentType) ? ".mov" : ".mp4";
        String key = cleanFolder + "/" + publicId + ext;

        PutObjectRequest putRequest = PutObjectRequest.builder()
                .bucket(bucket())
                .key(key)
                .contentType(StringUtils.hasText(contentType) ? contentType : "video/mp4")
                .build();

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(30))
                .putObjectRequest(putRequest)
                .build();

        String presignedUrl = s3Presigner.presignPutObject(presignRequest).url().toString();
        return new DirectUploadParams("r2", null, null, null, null, cleanFolder, key, presignedUrl);
    }

    @Override
    public StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType) {
        StorageLimits.validateFile(file, resourceType);
        String cleanFolder = folder.replaceAll("^/+|/+$", "");
        String ext = resourceType == StorageResourceType.VIDEO ? ".mp4" : ".jpg";
        String key = publicId.contains(".") ? cleanFolder + "/" + publicId : cleanFolder + "/" + publicId + ext;

        PutObjectRequest putRequest = PutObjectRequest.builder()
                .bucket(bucket())
                .key(key)
                .contentType(resourceType == StorageResourceType.VIDEO ? "video/mp4" : "image/jpeg")
                .build();

        s3Client.putObject(putRequest, file);
        return new StorageUploadResult(key, getPublicUrl(key, resourceType));
    }

    @Override
    public String getPublicUrl(String storageKey, StorageResourceType resourceType) {
        String baseUrl = props.storage().r2().publicBaseUrl().replaceAll("/+$", "");
        String cleanKey = storageKey.replaceAll("^/+", "");
        return baseUrl + "/" + cleanKey;
    }

    @Override
    public void download(String storageKeyOrUrl, Path targetPath, StorageResourceType resourceType) {
        String key = extractKey(storageKeyOrUrl);
        try {
            if (targetPath.getParent() != null) {
                Files.createDirectories(targetPath.getParent());
            }
            s3Client.getObject(
                    GetObjectRequest.builder().bucket(bucket()).key(key).build(),
                    targetPath
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to download R2 object: " + key, ex);
        }
    }

    @Override
    public void delete(String storageKey, StorageResourceType resourceType, boolean invalidate) {
        if (!StringUtils.hasText(storageKey)) {
            return;
        }
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucket())
                .key(storageKey)
                .build());
    }

    @Override
    public List<StorageObjectSummary> listOlderThan(String prefix, Instant cutoff, StorageResourceType resourceType) {
        String normalizedPrefix = prefix.replaceAll("^/+|/+$", "") + "/";
        return s3Client.listObjectsV2(ListObjectsV2Request.builder()
                        .bucket(bucket())
                        .prefix(normalizedPrefix)
                        .build())
                .contents()
                .stream()
                .filter(obj -> obj.lastModified().isBefore(cutoff))
                .map(obj -> new StorageObjectSummary(obj.key(), obj.lastModified()))
                .toList();
    }

    private String extractKey(String storageKeyOrUrl) {
        String baseUrl = props.storage().r2().publicBaseUrl().replaceAll("/+$", "") + "/";
        if (storageKeyOrUrl.startsWith(baseUrl)) {
            return storageKeyOrUrl.substring(baseUrl.length());
        }
        return storageKeyOrUrl;
    }

    private String bucket() {
        return props.storage().r2().bucket();
    }
}
