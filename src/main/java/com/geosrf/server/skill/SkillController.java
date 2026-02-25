package com.geosrf.server.skill;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * REST controller for managing Anthropic-style Skill Packages.
 * Each package is stored as a single JSON object in MinIO at:
 *   skills/{id}.json
 */
@RestController
@RequestMapping("/api/skills")
@ConditionalOnProperty(name = "storage.type", havingValue = "minio", matchIfMissing = true)
public class SkillController {

    private static final String SKILLS_PREFIX = "skills/";
    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final S3Client s3Client;

    @Value("${minio.bucket-name}")
    private String bucketName;

    public SkillController(S3Client s3Client) {
        this.s3Client = s3Client;
    }

    // ── List all skill packages ───────────────────────────────────────────────
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> listSkills() {
        try {
            ListObjectsV2Response listing = s3Client.listObjectsV2(
                    ListObjectsV2Request.builder()
                            .bucket(bucketName)
                            .prefix(SKILLS_PREFIX)
                            .build()
            );

            List<Map<String, Object>> packages = new ArrayList<>();
            for (S3Object obj : listing.contents()) {
                if (!obj.key().endsWith(".json")) continue;
                try {
                    byte[] bytes = s3Client.getObject(
                            GetObjectRequest.builder().bucket(bucketName).key(obj.key()).build(),
                            ResponseTransformer.toBytes()
                    ).asByteArray();
                    Map<String, Object> pkg = objectMapper.readValue(
                            bytes, new TypeReference<Map<String, Object>>() {}
                    );
                    packages.add(pkg);
                } catch (Exception e) {
                    // Skip malformed entries
                }
            }
            // Sort by updatedAt descending
            packages.sort((a, b) -> {
                String ua = (String) a.getOrDefault("updatedAt", "");
                String ub = (String) b.getOrDefault("updatedAt", "");
                return ub.compareTo(ua);
            });
            return ResponseEntity.ok(packages);
        } catch (S3Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to list skills: " + e.getMessage());
        }
    }

    // ── Save / update a skill package ─────────────────────────────────────────
    @PutMapping("/{id}")
    public ResponseEntity<Void> saveSkill(
            @PathVariable String id,
            @org.springframework.web.bind.annotation.RequestBody Map<String, Object> body
    ) {
        try {
            // Force the id to match the path variable
            body.put("id", id);
            byte[] bytes = objectMapper.writeValueAsBytes(body);
            String key = SKILLS_PREFIX + id + ".json";
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucketName)
                            .key(key)
                            .contentType("application/json")
                            .build(),
                    RequestBody.fromBytes(bytes)
            );
            return ResponseEntity.ok().build();
        } catch (IOException | S3Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to save skill: " + e.getMessage());
        }
    }

    // ── Delete a skill package ────────────────────────────────────────────────
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteSkill(@PathVariable String id) {
        try {
            String key = SKILLS_PREFIX + id + ".json";
            s3Client.deleteObject(
                    DeleteObjectRequest.builder().bucket(bucketName).key(key).build()
            );
            return ResponseEntity.noContent().build();
        } catch (S3Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to delete skill: " + e.getMessage());
        }
    }
}
