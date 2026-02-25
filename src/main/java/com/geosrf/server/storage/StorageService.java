package com.geosrf.server.storage;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;

public interface StorageService {
    /**
     * Store the file and return the unique key (path)
     * @param file The file to store
     * @param keyPrefix Optional prefix (e.g. "knowledge-bases/123")
     * @return The stored key/path
     * @throws IOException If storage fails
     */
    String store(MultipartFile file, String keyPrefix) throws IOException;

    /**
     * Delete the file by key
     * @param key The key/path of the file
     */
    void delete(String key);

    /**
     * Get resource by key
     * @param key The key/path of the file
     * @return The resource
     */
    Resource getResource(String key);

    /**
     * Download the object identified by {@code key} to a local file.
     * @param key  Storage key (MinIO object key or local relative path)
     * @param dest Absolute destination path
     * @throws IOException If download fails
     */
    void downloadToLocalFile(String key, Path dest) throws IOException;
}

