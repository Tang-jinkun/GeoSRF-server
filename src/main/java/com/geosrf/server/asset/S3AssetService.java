package com.geosrf.server.asset;

import com.geosrf.server.user.User;
import com.geosrf.server.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
@ConditionalOnProperty(name = "storage.type", havingValue = "minio", matchIfMissing = true)
public class S3AssetService implements AssetService {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final AssetRepository assetRepository;
    private final UserRepository userRepository;

    @Value("${minio.bucket-name}")
    private String bucketName;

    public S3AssetService(S3Client s3Client, S3Presigner s3Presigner, AssetRepository assetRepository, UserRepository userRepository) {
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
        this.assetRepository = assetRepository;
        this.userRepository = userRepository;
    }

    private void ensureBucketExists() {
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucketName).build());
        } catch (NoSuchBucketException e) {
            try {
                s3Client.createBucket(CreateBucketRequest.builder().bucket(bucketName).build());
            } catch (S3Exception ex) {
                // Bucket might have been created by another process
            }
        } catch (S3Exception e) {
             // Handle other S3 exceptions if necessary
             if (e.statusCode() == 404) {
                 try {
                    s3Client.createBucket(CreateBucketRequest.builder().bucket(bucketName).build());
                 } catch (S3Exception ex) {
                     // Ignore
                 }
             }
        }
    }

    @Override
    public Map<String, String> initUpload(String filename, String contentType, String userEmail) {
        return initUpload(filename, contentType, userEmail, "");
    }

    @Override
    public Map<String, String> initUpload(String filename, String contentType, String userEmail, String folderPath) {
        ensureBucketExists();
        // Use a UUID prefix to ensure uniqueness in storage
        String key = "uploads/" + UUID.randomUUID() + "-" + filename;
        
        CreateMultipartUploadResponse response = s3Client.createMultipartUpload(
                CreateMultipartUploadRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .contentType(contentType)
                        .build()
        );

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
        result.put("uploadId", response.uploadId());
        result.put("key", key);
        return result;
    }

    @Override
    public Map<String, String> initUpload(String filename, String contentType) {
        return initUpload(filename, contentType, null);
    }

    @Override
    public Map<String, Object> uploadChunk(String uploadId, String key, int partNumber, MultipartFile chunk) throws IOException {
        UploadPartResponse response = s3Client.uploadPart(
                UploadPartRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .uploadId(uploadId)
                        .partNumber(partNumber)
                        .build(),
                RequestBody.fromInputStream(chunk.getInputStream(), chunk.getSize())
        );

        Map<String, Object> result = new HashMap<>();
        result.put("ETag", response.eTag());
        result.put("PartNumber", partNumber);
        return result;
    }

    @Override
    public Map<String, String> completeUpload(String uploadId, String key, List<Map<String, Object>> parts) {
        List<CompletedPart> completedParts = parts.stream()
                .map(part -> CompletedPart.builder()
                        .partNumber(((Number) part.get("PartNumber")).intValue())
                        .eTag((String) part.get("ETag"))
                        .build())
                .collect(Collectors.toList());

        CompleteMultipartUploadResponse response = s3Client.completeMultipartUpload(
                CompleteMultipartUploadRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .uploadId(uploadId)
                        .multipartUpload(CompletedMultipartUpload.builder().parts(completedParts).build())
                        .build()
        );

        // Update Asset Metadata in DB
        assetRepository.findByS3Key(key).ifPresent(asset -> {
            asset.setStatus(Asset.AssetStatus.COMPLETED);
            // Size is not directly returned by completeMultipartUpload, need to headObject or sum parts?
            // Let's do a headObject to be sure, or just mark completed.
            try {
                HeadObjectResponse head = s3Client.headObject(HeadObjectRequest.builder().bucket(bucketName).key(key).build());
                asset.setSize(head.contentLength());
            } catch (Exception e) {
                // Ignore size update failure
            }
            assetRepository.save(asset);
        });

        Map<String, String> result = new HashMap<>();
        result.put("location", response.location());
        result.put("key", response.key());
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
        Optional<Asset> asset = assetRepository.findByS3Key(key);
        if (asset.isEmpty()) {
            String altKey = toSlashKey(key);
            if (altKey != null && !altKey.equals(key)) {
                asset = assetRepository.findByS3Key(altKey);
            }
        }
        if (asset.isEmpty()) {
            String altKey = toDashKey(key);
            if (altKey != null && !altKey.equals(key)) {
                asset = assetRepository.findByS3Key(altKey);
            }
        }
        if (asset.isPresent()) {
            return convertAssetToMap(asset.get());
        }
        return Optional.ofNullable(resolveReadableKey(key))
                .map(resolvedKey -> {
                    try {
                        HeadObjectResponse headObject = s3Client.headObject(HeadObjectRequest.builder().bucket(bucketName).key(resolvedKey).build());
                        return buildAssetMap(resolvedKey, headObject.contentLength(), headObject.lastModified().toString(), headObject.eTag());
                    } catch (Exception e) {
                        return null;
                    }
                })
                .orElse(null);
    }
    
    @Override
    public Map<String, Object> getAsset(String key, String userEmail) {
        return convertAssetToMap(requireOwnedAsset(key, userEmail));
    }

    private Map<String, Object> convertAssetToMap(Asset asset) {
        String readableKey = resolveReadableKey(asset.getS3Key());
        String url = s3Presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofHours(1))
                .getObjectRequest(GetObjectRequest.builder().bucket(bucketName).key(readableKey).build())
                .build()).url().toString();

        Map<String, Object> map = new HashMap<>();
        map.put("key", asset.getS3Key());
        map.put("name", asset.getFilename());
        map.put("size", asset.getSize());
        map.put("lastModified", asset.getCreatedAt().toString());
        map.put("etag", "db-record"); // Simplified
        map.put("url", url);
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
    private Map<String, Object> buildAssetMap(String key, Long size, String lastModified, String eTag) {
        String url = s3Presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofHours(1))
                .getObjectRequest(GetObjectRequest.builder().bucket(bucketName).key(key).build())
                .build()).url().toString();

        String fullKeyName = key.substring(key.lastIndexOf('/') + 1);
        String displayName = fullKeyName;
        if (fullKeyName.length() > 37 && fullKeyName.charAt(36) == '-') {
            try {
                UUID.fromString(fullKeyName.substring(0, 36));
                displayName = fullKeyName.substring(37);
            } catch (IllegalArgumentException e) {
                // Not a UUID, keep original name
            }
        }

        Map<String, Object> asset = new HashMap<>();
        asset.put("key", key);
        asset.put("name", displayName);
        asset.put("size", size);
        asset.put("lastModified", lastModified);
        asset.put("etag", eTag);
        asset.put("url", url);
        asset.put("type", getExtension(key).toUpperCase());
        asset.put("status", "Ready");
        return asset;
    }

    @Override
    public void deleteAsset(String key) {
        // Delete from DB
        assetRepository.findByS3Key(key).ifPresent(assetRepository::delete);
        // Delete from S3
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(key).build());
    }
    
    @Override
    public void deleteAsset(String key, String userEmail) {
        Asset asset = requireOwnedAsset(key, userEmail);
        assetRepository.delete(asset);
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(asset.getS3Key()).build());
    }

    @Override
    public Resource getResource(String key) {
        String readableKey = resolveReadableKey(key);
        return new InputStreamResource(
            s3Client.getObject(GetObjectRequest.builder()
                .bucket(bucketName)
                .key(readableKey)
                .build(), ResponseTransformer.toInputStream())
        );
    }
    
    @Override
    public Resource getResource(String key, String userEmail) {
        Asset asset = requireOwnedAsset(key, userEmail);
        String readableKey = resolveReadableKey(asset.getS3Key());
        return new InputStreamResource(
            s3Client.getObject(GetObjectRequest.builder()
                .bucket(bucketName)
                .key(readableKey)
                .build(), ResponseTransformer.toInputStream())
        );
    }

    private String resolveReadableKey(String key) {
        if (key == null || key.isBlank()) {
            return key;
        }
        String altKey = null;
        if (key.startsWith("uploads-") && !key.contains("/")) {
            altKey = toSlashKey(key);
        } else if (key.startsWith("uploads/")) {
            altKey = toDashKey(key);
        }
        if (altKey == null || altKey.equals(key)) {
            return key;
        }
        if (existsInS3(key)) {
            return key;
        }
        if (existsInS3(altKey)) {
            return altKey;
        }
        return key;
    }

    private boolean existsInS3(String key) {
        try {
            s3Client.headObject(HeadObjectRequest.builder().bucket(bucketName).key(key).build());
            return true;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            return true;
        }
    }

    private String toSlashKey(String key) {
        if (key != null && key.startsWith("uploads-") && !key.contains("/")) {
            return "uploads/" + key.substring("uploads-".length());
        }
        return key;
    }

    private String toDashKey(String key) {
        if (key != null && key.startsWith("uploads/")) {
            return "uploads-" + key.substring("uploads/".length());
        }
        return key;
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
        boolean exists = assetRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .anyMatch(a -> "application/x-directory".equals(a.getContentType())
                        && folderPath.equals(a.getFolderPath()));
        if (exists) return;

        Asset marker = new Asset();
        marker.setFilename(".folder");
        marker.setS3Key("folder-" + java.util.UUID.randomUUID() + "-" + folderPath.replace("/", "_"));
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
                try {
                    s3Client.deleteObject(software.amazon.awssdk.services.s3.model.DeleteObjectRequest.builder()
                            .bucket(bucketName).key(asset.getS3Key()).build());
                } catch (Exception ignored) {}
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

    @Override
    public String uploadLocalFile(java.nio.file.Path localPath, String filename, String contentType,
                                  String userEmail, String folderPath) throws java.io.IOException {
        ensureBucketExists();
        String prefix = (folderPath != null && !folderPath.isBlank()) ? folderPath : "model-outputs";
        String key = prefix + "/" + UUID.randomUUID() + "-" + filename;
        long size = java.nio.file.Files.size(localPath);

        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .contentType(contentType != null ? contentType : "application/octet-stream")
                        .build(),
                RequestBody.fromFile(localPath));

        Asset asset = new Asset();
        asset.setFilename(filename);
        asset.setS3Key(key);
        asset.setContentType(contentType != null ? contentType : "application/octet-stream");
        asset.setSize(size);
        asset.setStatus(Asset.AssetStatus.COMPLETED);
        asset.setFolderPath(folderPath != null ? folderPath : "");
        if (userEmail != null && !userEmail.isBlank()) {
            userRepository.findByEmail(userEmail).ifPresent(asset::setUser);
        }
        assetRepository.save(asset);
        return key;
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
        Asset asset = findAssetByKeyFlexible(key);
        if (asset == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Asset not found");
        }
        // Assets with no owner are system-uploaded (e.g. model run outputs) — allow any authenticated user.
        if (asset.getUser() != null && !asset.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden");
        }
        return asset;
    }

    private Asset findAssetByKeyFlexible(String key) {
        Optional<Asset> asset = assetRepository.findByS3Key(key);
        if (asset.isEmpty()) {
            String altKey = toSlashKey(key);
            if (altKey != null && !altKey.equals(key)) {
                asset = assetRepository.findByS3Key(altKey);
            }
        }
        if (asset.isEmpty()) {
            String altKey = toDashKey(key);
            if (altKey != null && !altKey.equals(key)) {
                asset = assetRepository.findByS3Key(altKey);
            }
        }
        return asset.orElse(null);
    }
}
