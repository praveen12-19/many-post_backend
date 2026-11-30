package com.manypost.storage;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

public interface StorageService {

    String provider();

    DirectUploadParams createDirectUploadParams(String folder, String publicId, String contentType);

    StorageUploadResult upload(String folder, String publicId, Path file, StorageResourceType resourceType);

    String getPublicUrl(String storageKey, StorageResourceType resourceType);

    void download(String storageKeyOrUrl, Path targetPath, StorageResourceType resourceType);

    void delete(String storageKey, StorageResourceType resourceType, boolean invalidate);

    List<StorageObjectSummary> listOlderThan(String prefix, Instant cutoff, StorageResourceType resourceType);
}
