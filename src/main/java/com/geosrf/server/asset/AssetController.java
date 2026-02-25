package com.geosrf.server.asset;

import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/assets")
public class AssetController {

    private final AssetService assetService;

    public AssetController(AssetService assetService) {
        this.assetService = assetService;
    }

    @PostMapping("/upload/init")
    public ResponseEntity<Map<String, String>> initUpload(
            @RequestBody Map<String, String> request,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        String filename = request.get("filename");
        String contentType = request.get("contentType");
        String folderPath = request.getOrDefault("folderPath", "");
        return ResponseEntity.ok(assetService.initUpload(filename, contentType, userEmail, folderPath));
    }

    @PostMapping("/upload/chunk")
    public ResponseEntity<Map<String, Object>> uploadChunk(
            @RequestParam("uploadId") String uploadId,
            @RequestParam("key") String key,
            @RequestParam("partNumber") int partNumber,
            @RequestParam("chunk") MultipartFile chunk,
            @AuthenticationPrincipal UserDetails userDetails
    ) throws IOException {
        requireUserEmail(userDetails);
        return ResponseEntity.ok(assetService.uploadChunk(uploadId, key, partNumber, chunk));
    }

    @PostMapping("/upload/complete")
    public ResponseEntity<Map<String, String>> completeUpload(
            @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        requireUserEmail(userDetails);
        String uploadId = (String) request.get("uploadId");
        String key = (String) request.get("key");
        List<Map<String, Object>> parts = (List<Map<String, Object>>) request.get("parts");
        return ResponseEntity.ok(assetService.completeUpload(uploadId, key, parts));
    }

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> listAssets(@AuthenticationPrincipal UserDetails userDetails) {
        String userEmail = requireUserEmail(userDetails);
        return ResponseEntity.ok(assetService.listAssets(userEmail));
    }
    
    @GetMapping("/my")
    public ResponseEntity<List<Map<String, Object>>> listMyAssets(@AuthenticationPrincipal UserDetails userDetails) {
        String userEmail = requireUserEmail(userDetails);
        return ResponseEntity.ok(assetService.listAssets(userEmail));
    }

    @GetMapping("/detail")
    public ResponseEntity<Map<String, Object>> getAsset(
            @RequestParam("key") String key,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        Map<String, Object> asset = assetService.getAsset(key, userEmail);
        if (asset == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Asset not found");
        }
        return ResponseEntity.ok(asset);
    }

    @GetMapping("/download/{key}")
    public ResponseEntity<Resource> downloadAsset(
            @PathVariable String key,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        Map<String, Object> asset = assetService.getAsset(key, userEmail);
        if (asset == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Asset not found");
        }
        Resource resource = assetService.getResource(key, userEmail);
        if (resource == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Asset not found");
        }
        String filename = resource.getFilename();
        if (asset.containsKey("name")) {
            filename = (String) asset.get("name");
        }
        
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(resource);
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAsset(
            @RequestParam("key") String key,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        assetService.deleteAsset(key, userEmail);
        return ResponseEntity.ok().build();
    }
    
    @PutMapping("/{key}/tags")
    public ResponseEntity<Void> updateTags(
            @PathVariable String key,
            @RequestBody List<String> tags,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        assetService.updateTags(key, tags, userEmail);
        return ResponseEntity.ok().build();
    }

    @PatchMapping("/rename")
    public ResponseEntity<Void> renameAsset(
            @RequestBody Map<String, String> request,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        String key = request.get("key");
        String newName = request.get("newName");
        if (key == null || newName == null || newName.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        assetService.renameAsset(key, newName, userEmail);
        return ResponseEntity.ok().build();
    }

    @PatchMapping("/move")
    public ResponseEntity<Void> moveAsset(
            @RequestBody Map<String, String> request,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        String key = request.get("key");
        String folderPath = request.getOrDefault("folderPath", "");
        if (key == null) {
            return ResponseEntity.badRequest().build();
        }
        assetService.moveAsset(key, folderPath, userEmail);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/folders")
    public ResponseEntity<List<String>> listFolderPaths(
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        return ResponseEntity.ok(assetService.listFolderPaths(userEmail));
    }

    @PostMapping("/folders")
    public ResponseEntity<Void> createFolder(
            @RequestBody Map<String, String> request,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        String folderPath = request.get("folderPath");
        if (folderPath == null || folderPath.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        assetService.createFolder(folderPath, userEmail);
        return ResponseEntity.ok().build();
    }

    @PatchMapping("/folders/rename")
    public ResponseEntity<Void> renameFolder(
            @RequestBody Map<String, String> request,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        String folderPath = request.get("folderPath");
        String newName = request.get("newName");
        if (folderPath == null || newName == null || newName.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        assetService.renameFolder(folderPath, newName, userEmail);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/folders")
    public ResponseEntity<Void> deleteFolder(
            @RequestParam("path") String folderPath,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        if (folderPath == null || folderPath.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        assetService.deleteFolder(folderPath, userEmail);
        return ResponseEntity.ok().build();
    }

    @PatchMapping("/folders/move")
    public ResponseEntity<Void> moveFolder(
            @RequestBody Map<String, String> request,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String userEmail = requireUserEmail(userDetails);
        String folderPath = request.get("folderPath");
        String newParentPath = request.getOrDefault("newParentPath", "");
        if (folderPath == null || folderPath.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        assetService.moveFolder(folderPath, newParentPath, userEmail);
        return ResponseEntity.ok().build();
    }

    private String requireUserEmail(UserDetails userDetails) {
        if (userDetails == null || userDetails.getUsername() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return userDetails.getUsername();
    }
}
