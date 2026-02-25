package com.geosrf.server.asset;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public interface AssetService {
    // Add userEmail parameter
    Map<String, String> initUpload(String filename, String contentType, String userEmail);
    
    // Keep old method for compatibility
    Map<String, String> initUpload(String filename, String contentType);

    Map<String, Object> uploadChunk(String uploadId, String key, int partNumber, MultipartFile chunk) throws IOException;

    Map<String, String> completeUpload(String uploadId, String key, List<Map<String, Object>> parts);

    List<Map<String, Object>> listAssets();
    
    // Add user-specific listing
    List<Map<String, Object>> listAssets(String userEmail);

    Map<String, Object> getAsset(String key);
    
    Map<String, Object> getAsset(String key, String userEmail);

    void deleteAsset(String key);
    
    void deleteAsset(String key, String userEmail);

    Resource getResource(String key);
    
    Resource getResource(String key, String userEmail);
    
    // New method for tags
    void updateTags(String key, List<String> tags);
    
    void updateTags(String key, List<String> tags, String userEmail);

    // Rename the display name of an asset (not the storage key)
    void renameAsset(String key, String newName, String userEmail);

    // Move an asset to a different virtual folder path
    void moveAsset(String key, String folderPath, String userEmail);

    // List all distinct folder paths for a user
    List<String> listFolderPaths(String userEmail);

    // Initialize upload with target folder
    Map<String, String> initUpload(String filename, String contentType, String userEmail, String folderPath);

    // Create an explicit (empty) virtual folder
    void createFolder(String folderPath, String userEmail);

    /**
     * Rename a virtual folder by updating the folderPath prefix of every asset
     * inside it (and all sub-folders).
     * @param oldPath  Current full folder path (e.g. "carbon/outputs")
     * @param newName  New last-segment name (e.g. "results")
     */
    void renameFolder(String oldPath, String newName, String userEmail);

    /**
     * Delete a virtual folder and every asset inside it (including sub-folders).
     */
    void deleteFolder(String folderPath, String userEmail);

    /**
     * Move a folder under a new parent.
     * @param folderPath    Current full path (e.g. "carbon/outputs")
     * @param newParentPath New parent path (empty string = root)
     */
    void moveFolder(String folderPath, String newParentPath, String userEmail);

    /**
     * Upload a local file directly into the asset store and register it in the DB.
     * @param localPath   Absolute path to the local file
     * @param filename    Display filename
     * @param contentType MIME type
     * @param userEmail   Owner's email (may be null for system uploads)
     * @param folderPath  Virtual folder path (empty = root)
     * @return The storage key (s3Key) of the created asset
     */
    String uploadLocalFile(java.nio.file.Path localPath, String filename, String contentType,
                           String userEmail, String folderPath) throws java.io.IOException;
}
