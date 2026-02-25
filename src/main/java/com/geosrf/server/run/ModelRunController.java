package com.geosrf.server.run;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;

import java.net.MalformedURLException;
import java.nio.file.*;
import java.security.Principal;
import java.util.*;

@RestController
@RequestMapping("/api/models")
public class ModelRunController {

    private static final Path INPUT_TEMP = Paths.get("storage-uploads", "model-inputs");

    @Autowired
    private ModelRunService runService;

    // ── Create a run ─────────────────────────────────────────────────────────

    /**
     * Accepts a multipart/form-data POST.
     * Each text field becomes a plain-value input.
     * Each file field is saved locally and its path is used as the input value.
     */
    @PostMapping(value = "/{modelId}/runs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ModelRunDocument> createRun(
            @PathVariable String modelId,
            HttpServletRequest request,
            Principal principal) throws Exception {

        Map<String, String> inputs = new LinkedHashMap<>();

        // Text parameters
        Enumeration<String> paramNames = request.getParameterNames();
        while (paramNames.hasMoreElements()) {
            String name = paramNames.nextElement();
            inputs.put(name, request.getParameter(name));
        }

        // File parameters
        if (request instanceof MultipartHttpServletRequest multipart) {
            Files.createDirectories(INPUT_TEMP);
            multipart.getFileMap().forEach((paramName, file) -> {
                if (!file.isEmpty()) {
                    try {
                        String filename = UUID.randomUUID() + "-" + file.getOriginalFilename();
                        Path dest = INPUT_TEMP.resolve(filename);
                        file.transferTo(dest.toAbsolutePath().toFile());
                        inputs.put(paramName, dest.toAbsolutePath().toString());
                    } catch (Exception e) {
                        throw new RuntimeException("Failed to save input file for param: " + paramName, e);
                    }
                }
            });
        }

        String ownerEmail = (principal != null) ? principal.getName() : null;
        ModelRunDocument run = runService.createRun(modelId, inputs, ownerEmail);
        return ResponseEntity.ok(run);
    }

    // ── Query runs ───────────────────────────────────────────────────────────

    @GetMapping("/{modelId}/runs")
    public List<ModelRunDocument> listRuns(@PathVariable String modelId) {
        return runService.listRunsForModel(modelId);
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<ModelRunDocument> getRun(@PathVariable String runId) {
        return runService.getRun(runId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // ── Output file access ───────────────────────────────────────────────────

    /**
     * Streams an output file from the run's workspace.
     * Uses inline disposition so the browser can preview images / text.
     */
    @GetMapping("/runs/{runId}/output-file")
    public ResponseEntity<Resource> getOutputFile(
            @PathVariable String runId,
            @RequestParam String filename) {

        // Always use the workspace path stored on the run document.
        // This is the "Workspace Directory" from the model configuration.
        ModelRunDocument run = runService.getRun(runId).orElse(null);
        if (run == null) {
            return ResponseEntity.notFound().build();
        }
        String stored = run.getWorkspacePath();
        if (stored == null || stored.isBlank()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "No workspace path recorded for run " + runId);
        }
        Path workspace = Paths.get(stored);
        Path file = workspace.resolve(filename).normalize();

        // Security: must stay within workspace
        if (!file.startsWith(workspace)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid path");
        }
        if (!Files.exists(file)) {
            return ResponseEntity.notFound().build();
        }

        try {
            Resource resource = new UrlResource(file.toUri());
            String contentType = detectContentType(filename);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "inline; filename=\"" + filename + "\"")
                    .body(resource);
        } catch (MalformedURLException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    // ── Helper ───────────────────────────────────────────────────────────────

    private String detectContentType(String filename) {
        String lower = filename.toLowerCase();
        if (lower.endsWith(".csv"))                           return "text/csv";
        if (lower.endsWith(".txt") || lower.endsWith(".log")) return "text/plain";
        if (lower.endsWith(".json"))                          return "application/json";
        if (lower.endsWith(".png"))                           return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg"))return "image/jpeg";
        if (lower.endsWith(".html"))                          return "text/html";
        return "application/octet-stream";
    }
}
