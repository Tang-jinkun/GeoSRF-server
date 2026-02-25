package com.geosrf.server.asset;

import com.geosrf.server.user.User;
import com.geosrf.server.user.UserRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@ConditionalOnProperty(name = "storage.type", havingValue = "local")
public class LocalAssetService implements AssetService {

    private final Path rootLocation = Paths.get("storage-assets");
    private final AssetRepository assetRepository;
    private final UserRepository userRepository;

    @Override
    public String uploadLocalFile(java.nio.file.Path localPath, String filename, String contentType,
                                  String userEmail, String folderPath) throws java.io.IOException {
        String prefix = (folderPath != null && !folderPath.isBlank()) ? folderPath : "model-outputs";
        String key = prefix + "/" + UUID.randomUUID() + "-" + filename;
        Path dest = rootLocation.resolve(key);
        java.nio.file.Files.createDirectories(dest.getParent());
        java.nio.file.Files.copy(localPath, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        Asset asset = new Asset();
        asset.setFilename(filename);
        asset.setS3Key(key);
        asset.setContentType(contentType != null ? contentType : "application/octet-stream");
        asset.setSize(java.nio.file.Files.size(localPath));
        asset.setStatus(Asset.AssetStatus.COMPLETED);
        asset.setFolderPath(folderPath != null ? folderPath : "");
        if (userEmail != null) {
            userRepository.findByEmail(userEmail).ifPresent(asset::setUser);
        }
        assetRepository.save(asset);
        return key;
    }

    public LocalAssetService(AssetRepository assetRepository, UserRepository userRepository) {
        this.assetRepository = assetRepository;
        this.userRepository = userRepository;
        try {
            Files.createDirectories(rootLocation);
        } catch (IOException e) {
            throw new RuntimeException("Could not initialize storage location", e);
        }
    }

    @Override
    public Map<String, String> initUpload(String filename, String contentType, String userEmail) {
        return initUpload(filename, contentType, userEmail, "");
    }

    @Override
    public Map<String, String> initUpload(String filename, String contentType, String userEmail, String folderPath) {
        String key = "uploads-" + UUID.randomUUID() + "-" + filename;
        String uploadId = UUID.randomUUID().toString();
        
        // Save Asset Metadata to DB
        Asset asset = new Asset();
        asset.setFilename(filename);
        asset.setS3Key(key);
        asset.setContentType(contentType);
        asset.setStatus(Asset.AssetStatus.UPLOADING);
        asset.setUser(requireUser(userEmail));
        asset.setFolderPath(folderPath != null ? folderPath : "");
        
        assetRepository.save(asset);

        Map<String, String> result = new HashMap<>();
        result.put("uploadId", uploadId);
        result.put("key", key);
        return result;
    }

    @Override
    public Map<String, String> initUpload(String filename, String contentType) {
        return initUpload(filename, contentType, null);
    }

    @Override
    public Map<String, Object> uploadChunk(String uploadId, String key, int partNumber, MultipartFile chunk) throws IOException {
        Path uploadDir = rootLocation.resolve("temp-" + uploadId);
        if (!Files.exists(uploadDir)) {
            Files.createDirectories(uploadDir);
        }

        Path chunkPath = uploadDir.resolve(String.format("part-%05d", partNumber));
        try (var inputStream = chunk.getInputStream()) {
            Files.copy(inputStream, chunkPath, StandardCopyOption.REPLACE_EXISTING);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("ETag", "local-etag-" + partNumber);
        result.put("PartNumber", partNumber);
        return result;
    }

    @Override
    public Map<String, String> completeUpload(String uploadId, String key, List<Map<String, Object>> parts) {
        Path uploadDir = rootLocation.resolve("temp-" + uploadId);
        Path finalFile = rootLocation.resolve(key);
        
        try {
            if (Files.exists(finalFile)) {
                Files.delete(finalFile);
            }
            Files.createFile(finalFile);

            // Sort parts
            parts.sort(Comparator.comparingInt(p -> ((Number) p.get("PartNumber")).intValue()));

            // Merge chunks
            try (var os = Files.newOutputStream(finalFile, StandardOpenOption.APPEND)) {
                for (Map<String, Object> part : parts) {
                    int partNumber = ((Number) part.get("PartNumber")).intValue();
                    Path chunkPath = uploadDir.resolve(String.format("part-%05d", partNumber));
                    if (Files.exists(chunkPath)) {
                        Files.copy(chunkPath, os);
                    }
                }
            }
            
            // Clean up temp dir
            try (Stream<Path> walk = Files.walk(uploadDir)) {
                walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.delete(p); } catch (IOException e) {}
                    });
            }
            
        } catch (IOException e) {
            throw new RuntimeException("Failed to complete upload", e);
        }

        // Update Asset Metadata in DB
        assetRepository.findByS3Key(key).ifPresent(asset -> {
            asset.setStatus(Asset.AssetStatus.COMPLETED);
            try {
                asset.setSize(Files.size(finalFile));
            } catch (IOException e) {
                // Ignore
            }
            assetRepository.save(asset);
        });

        Map<String, String> result = new HashMap<>();
        result.put("location", finalFile.toUri().toString());
        result.put("key", key);
        return result;
    }

    @Override
    public List<Map<String, Object>> listAssets() {
        return assetRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::convertAssetToMap)
                .collect(Collectors.toList());
    }

    @Override
    public List<Map<String, Object>> listAssets(String userEmail) {
        User user = requireUser(userEmail);
        List<Asset> owned   = assetRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        List<Asset> unowned = assetRepository.findByUserIsNullOrderByCreatedAtDesc();
        List<Asset> combined = new java.util.ArrayList<>();
        combined.addAll(owned);
        combined.addAll(unowned);
        combined.sort(java.util.Comparator.comparing(Asset::getCreatedAt).reversed());
        return combined.stream().map(this::convertAssetToMap).collect(Collectors.toList());
    }

    @Override
    public Map<String, Object> getAsset(String key) {
        return assetRepository.findByS3Key(key)
                .map(this::convertAssetToMap)
                .orElseGet(() -> {
                    // Fallback to local file check
                    Path file = rootLocation.resolve(key);
                    try {
                        if (Files.exists(file)) {
                            return buildAssetMap(file);
                        }
                    } catch (IOException e) {
                        // ignore
                    }
                    return null;
                });
    }
    
    @Override
    public Map<String, Object> getAsset(String key, String userEmail) {
        return convertAssetToMap(requireOwnedAsset(key, userEmail));
    }

    private Map<String, Object> convertAssetToMap(Asset asset) {
        Map<String, Object> map = new HashMap<>();
        map.put("key", asset.getS3Key());
        map.put("name", asset.getFilename());
        map.put("size", asset.getSize());
        map.put("lastModified", asset.getCreatedAt().toString());
        map.put("etag", "db-record");
        map.put("url", "/api/assets/download/" + asset.getS3Key());
        map.put("type", getExtension(asset.getFilename()).toUpperCase());
        map.put("status", asset.getStatus().toString());
        map.put("tags", asset.getTags());
        map.put("folderPath", asset.getFolderPath() != null ? asset.getFolderPath() : "");
        if (asset.getUser() != null) {
            map.put("owner", asset.getUser().getName());
        }
        return map;
    }

    // Keep old method for fallback
    private Map<String, Object> buildAssetMap(Path path) throws IOException {
        Map<String, Object> asset = new HashMap<>();
        String filename = path.getFileName().toString();
        asset.put("key", filename);
        asset.put("name", filename);
        asset.put("size", Files.size(path));
        asset.put("lastModified", Files.getLastModifiedTime(path).toString());
        asset.put("etag", "local-etag");
        asset.put("url", "/api/assets/download/" + filename); 
        asset.put("type", getExtension(filename).toUpperCase());
        asset.put("status", "Ready");
        return asset;
    }

    @Override
    public void deleteAsset(String key) {
        assetRepository.findByS3Key(key).ifPresent(assetRepository::delete);
        try {
            Files.deleteIfExists(rootLocation.resolve(key));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
    
    @Override
    public void deleteAsset(String key, String userEmail) {
        Asset asset = requireOwnedAsset(key, userEmail);
        assetRepository.delete(asset);
        try {
            Files.deleteIfExists(rootLocation.resolve(asset.getS3Key()));
        } catch (IOException e) {
            throw new RuntimeException("Could not read file: " + asset.getS3Key(), e);
        }
    }

    @Override
    public Resource getResource(String key) {
        try {
            Path file = rootLocation.resolve(key);
            Resource resource = new UrlResource(file.toUri());
            if (resource.exists() || resource.isReadable()) {
                return resource;
            } else {
                throw new RuntimeException("Could not read file: " + key);
            }
        } catch (MalformedURLException e) {
            throw new RuntimeException("Could not read file: " + key, e);
        }
    }
    
    @Override
    public Resource getResource(String key, String userEmail) {
        Asset asset = requireOwnedAsset(key, userEmail);
        try {
            Path file = rootLocation.resolve(asset.getS3Key());
            Resource resource = new UrlResource(file.toUri());
            if (resource.exists() || resource.isReadable()) {
                return resource;
            } else {
                throw new RuntimeException("Could not read file: " + asset.getS3Key());
            }
        } catch (MalformedURLException e) {
            throw new RuntimeException("Could not read file: " + asset.getS3Key(), e);
        }
    }

    @Override
    public void updateTags(String key, List<String> tags) {
        assetRepository.findByS3Key(key).ifPresent(asset -> {
            asset.setTags(tags);
            assetRepository.save(asset);
        });
    }
    
    @Override
    public void updateTags(String key, List<String> tags, String userEmail) {
        Asset asset = requireOwnedAsset(key, userEmail);
        asset.setTags(tags);
        assetRepository.save(asset);
    }

    @Override
    public void renameAsset(String key, String newName, String userEmail) {
        Asset asset = requireOwnedAsset(key, userEmail);
        asset.setFilename(newName);
        asset.setUpdatedAt(java.time.Instant.now());
        assetRepository.save(asset);
    }

    @Override
    public void moveAsset(String key, String folderPath, String userEmail) {
        Asset asset = requireOwnedAsset(key, userEmail);
        asset.setFolderPath(folderPath != null ? folderPath : "");
        asset.setUpdatedAt(java.time.Instant.now());
        assetRepository.save(asset);
    }

    @Override
    public List<String> listFolderPaths(String userEmail) {
        User user = requireUser(userEmail);
        return assetRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .map(a -> a.getFolderPath() != null ? a.getFolderPath() : "")
                .filter(p -> !p.isBlank())
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    @Override
    public void createFolder(String folderPath, String userEmail) {
        if (folderPath == null || folderPath.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "folderPath must not be blank");
        }
        User user = requireUser(userEmail);
        // Check if a marker for this exact path already exists
        boolean exists = assetRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .anyMatch(a -> "application/x-directory".equals(a.getContentType())
                        && folderPath.equals(a.getFolderPath()));
        if (exists) return;

        Asset marker = new Asset();
        marker.setFilename(".folder");
        marker.setS3Key("folder-" + UUID.randomUUID() + "-" + folderPath.replace("/", "_"));
        marker.setContentType("application/x-directory");
        marker.setFolderPath(folderPath);
        marker.setSize(0L);
        marker.setStatus(Asset.AssetStatus.COMPLETED);
        marker.setUser(user);
        assetRepository.save(marker);
    }

    @Override
    public void renameFolder(String oldPath, String newName, String userEmail) {
        User user = requireUser(userEmail);
        int lastSlash = oldPath.lastIndexOf('/');
        String parent = lastSlash >= 0 ? oldPath.substring(0, lastSlash) : "";
        String newPath = parent.isBlank() ? newName : parent + "/" + newName;
        applyFolderPathRename(user, oldPath, newPath);
    }

    @Override
    public void deleteFolder(String folderPath, String userEmail) {
        User user = requireUser(userEmail);
        List<Asset> assets = assetRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        for (Asset asset : assets) {
            String fp = asset.getFolderPath();
            if (fp == null) continue;
            if (fp.equals(folderPath) || fp.startsWith(folderPath + "/")) {
                assetRepository.delete(asset);
                try { Files.deleteIfExists(rootLocation.resolve(asset.getS3Key())); }
                catch (IOException ignored) {}
            }
        }
    }

    @Override
    public void moveFolder(String folderPath, String newParentPath, String userEmail) {
        User user = requireUser(userEmail);
        int lastSlash = folderPath.lastIndexOf('/');
        String lastName = lastSlash >= 0 ? folderPath.substring(lastSlash + 1) : folderPath;
        String newPath = (newParentPath == null || newParentPath.isBlank())
                ? lastName : newParentPath + "/" + lastName;
        applyFolderPathRename(user, folderPath, newPath);
    }

    private void applyFolderPathRename(User user, String oldPath, String newPath) {
        List<Asset> assets = assetRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        for (Asset asset : assets) {
            String fp = asset.getFolderPath();
            if (fp == null) continue;
            if (fp.equals(oldPath)) {
                asset.setFolderPath(newPath);
                assetRepository.save(asset);
            } else if (fp.startsWith(oldPath + "/")) {
                asset.setFolderPath(newPath + fp.substring(oldPath.length()));
                assetRepository.save(asset);
            }
        }
    }

    private String getExtension(String filename) {
        int dotIndex = filename.lastIndexOf('.');
        return dotIndex == -1 ? "UNKNOWN" : filename.substring(dotIndex + 1);
    }

    private User requireUser(String userEmail) {
        if (userEmail == null || userEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized"));
    }

    private Asset requireOwnedAsset(String key, String userEmail) {
        User user = requireUser(userEmail);
        Asset asset = assetRepository.findByS3Key(key).orElse(null);
        if (asset == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Asset not found");
        }
        // Assets with no owner are system-uploaded (e.g. model run outputs) — allow any authenticated user.
        if (asset.getUser() != null && !asset.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden");
        }
        return asset;
    }
}
