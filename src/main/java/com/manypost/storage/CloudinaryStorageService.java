package com.manypost.storage;

import com.cloudinary.Cloudinary;
import com.cloudinary.api.ApiResponse;
import com.cloudinary.utils.ObjectUtils;
import com.manypost.common.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "cloudinary", matchIfMissing = true)
public class CloudinaryStorageService implements StorageService {

    private final Cloudinary cloudinary;
    private final AppProperties props;
    private final Clock clock;
    private final HttpClient httpClient;

    public CloudinaryStorageService(Cloudinary cloudinary, AppProperties props, Clock clock) {
        this.cloudinary = cloudinary;
        this.props = props;
        this.clock = clock;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public String provider() {
        return "cloudinary";
    }

    @Override
    public DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType) {
        AppProperties.Storage.Cloudinary cfg = props.storage().cloudinary();
        String cleanFolder = stripSlashes(folder);
        long timestamp = clock.instant().getEpochSecond();

        Map<String, Object> paramsToSign = new LinkedHashMap<>();
        paramsToSign.put("folder", cleanFolder);
        paramsToSign.put("public_id", publicId);
        paramsToSign.put("timestamp", timestamp);

        String signature = cloudinary.apiSignRequest(paramsToSign, cfg.apiSecret(), cloudinary.config.signatureVersion);
        String uploadUrl = "https://api.cloudinary.com/v1_1/" + cfg.cloudName() + "/video/upload";

        return new DirectUploadParams(
                "cloudinary",
                cfg.cloudName(),
                cfg.apiKey(),
                timestamp,
                signature,
                cleanFolder,
                publicId,
                uploadUrl
        );
    }

    @Override
    public StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType) {
        StorageLimits.validateFile(file, resourceType);
        String cleanFolder = stripSlashes(folder);
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> result = cloudinary.uploader().upload(
                    file.toFile(),
                    ObjectUtils.asMap(
                            "folder", cleanFolder,
                            "public_id", publicId,
                            "resource_type", toSdkType(resourceType),
                            "overwrite", true
                    )
            );
            String storedPublicId = String.valueOf(result.get("public_id"));
            String secureUrl = String.valueOf(result.get("secure_url"));
            return new StorageUploadResult(storedPublicId, secureUrl);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to upload file to Cloudinary", ex);
        }
    }

    @Override
    public String getPublicUrl(String storageKey, StorageResourceType resourceType) {
        if (resourceType == StorageResourceType.VIDEO) {
            String keyWithoutExt = storageKey.endsWith(".mp4")
                    ? storageKey.substring(0, storageKey.length() - 4)
                    : storageKey;
            return cloudinary.url()
                    .resourceType("video")
                    .secure(true)
                    .forceVersion(false)
                    .format("mp4")
                    .generate(keyWithoutExt);
        }
        return cloudinary.url()
                .resourceType("image")
                .secure(true)
                .forceVersion(false)
                .generate(storageKey);
    }

    @Override
    public void download(String storageKeyOrUrl, Path targetPath, StorageResourceType resourceType) {
        String downloadUrl = (storageKeyOrUrl.startsWith("http://") || storageKeyOrUrl.startsWith("https://"))
                ? storageKeyOrUrl
                : getPublicUrl(storageKeyOrUrl, resourceType);
        try {
            if (targetPath.getParent() != null) {
                Files.createDirectories(targetPath.getParent());
            }
            HttpRequest request = HttpRequest.newBuilder(URI.create(downloadUrl))
                    .timeout(Duration.ofMinutes(2))
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Cloudinary download failed with status " + response.statusCode());
            }
            try (InputStream body = response.body()) {
                Files.copy(body, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while downloading from Cloudinary", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to download from Cloudinary", ex);
        }
    }

    @Override
    public void delete(String storageKey, StorageResourceType resourceType, boolean invalidate) {
        if (!StringUtils.hasText(storageKey)) {
            return;
        }
        try {
            cloudinary.uploader().destroy(
                    storageKey,
                    ObjectUtils.asMap(
                            "resource_type", toSdkType(resourceType),
                            "invalidate", invalidate
                    )
            );
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to delete Cloudinary asset: " + storageKey, ex);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<StorageObjectSummary> listOlderThan(String prefix, Instant cutoff, StorageResourceType resourceType) {
        try {
            String normalizedPrefix = stripSlashes(prefix) + "/";
            ApiResponse response = cloudinary.api().resources(ObjectUtils.asMap(
                    "type", "upload",
                    "prefix", normalizedPrefix,
                    "resource_type", toSdkType(resourceType),
                    "max_results", 100
            ));
            Object rawResources = response.get("resources");
            if (!(rawResources instanceof List<?> entries)) {
                return List.of();
            }
            List<StorageObjectSummary> result = new ArrayList<>();
            for (Object entryObj : entries) {
                if (entryObj instanceof Map<?, ?> entry) {
                    Object publicIdObj = entry.get("public_id");
                    Object createdAtObj = entry.get("created_at");
                    if (publicIdObj != null && createdAtObj != null) {
                        Instant createdAt = OffsetDateTime.parse(createdAtObj.toString()).toInstant();
                        if (createdAt.isBefore(cutoff)) {
                            result.add(new StorageObjectSummary(publicIdObj.toString(), createdAt));
                        }
                    }
                }
            }
            return result;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to list Cloudinary resources under prefix " + prefix, ex);
        }
    }

    private String toSdkType(StorageResourceType resourceType) {
        return resourceType == StorageResourceType.VIDEO ? "video" : "image";
    }

    private String stripSlashes(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("^/+|/+$", "");
    }
}
