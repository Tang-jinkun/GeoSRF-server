package com.geosrf.server.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geosrf.server.asset.AssetService;
import com.geosrf.server.catalog.InvestModelCatalogService;
import com.geosrf.server.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class ModelRunService {

    private static final Logger log = LoggerFactory.getLogger(ModelRunService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** Fallback root only used when the user does not provide a workspace_dir. */
    private static final Path DEFAULT_WORKSPACE_BASE = Paths.get("storage-uploads", "model-runs");
    private static final Path INPUTS_CACHE = Paths.get("storage-uploads", "inputs-cache");

    @Value("${invest.service.url:http://localhost:8001}")
    private String pythonServiceUrl;

    @Autowired
    private ModelRunRepository runRepository;

    @Autowired
    private InvestModelCatalogService catalogService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private AssetService assetService;

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Persists a new run and kicks off async execution.
     */
    public ModelRunDocument createRun(String modelId, Map<String, String> inputs, String ownerEmail) {
        ModelRunDocument run = new ModelRunDocument();
        run.setModelId(modelId);
        run.setOwnerEmail(ownerEmail);

        catalogService.getModelById(modelId).ifPresent(m -> {
            run.setModelName(m.getName());
        });

        run.setInputs(inputs);
        runRepository.save(run);

        executeAsync(run.getId());
        return run;
    }

    /** Backward-compatible overload (no owner). */
    public ModelRunDocument createRun(String modelId, Map<String, String> inputs) {
        return createRun(modelId, inputs, null);
    }

    public Optional<ModelRunDocument> getRun(String runId) {
        return runRepository.findById(runId);
    }

    public List<ModelRunDocument> listRunsForModel(String modelId) {
        return runRepository.findByModelIdOrderByCreatedAtDesc(modelId);
    }

    // ── Async Execution ───────────────────────────────────────────────────────

    @Async("modelRunExecutor")
    public void executeAsync(String runId) {
        ModelRunDocument run = runRepository.findById(runId).orElse(null);
        if (run == null) return;

        // ── Resolve workspace_dir: the model configuration's "workspace_dir" field
        //    is the authoritative source for the local execution directory.
        //    Only fall back to a server-managed default when none is supplied.
        String userWorkspaceDir = run.getInputs().get("workspace_dir");
        Path workspace;
        if (userWorkspaceDir != null && !userWorkspaceDir.isBlank()) {
            workspace = Paths.get(userWorkspaceDir).toAbsolutePath();
            log.info("Run {}: using user-supplied workspace_dir = {}", runId, workspace);
        } else {
            workspace = DEFAULT_WORKSPACE_BASE.resolve(runId).resolve("workspace").toAbsolutePath();
            log.info("Run {}: workspace_dir not supplied, falling back to {}", runId, workspace);
        }

        // ── Resolve the MinIO asset folder: "_output_asset_folder" is a reserved
        //    system field (stripped before being sent to InVEST) that lets the
        //    caller explicitly state where outputs should land in the asset store.
        //    Falls back to "runs/<runId>" when not provided.
        String userAssetFolder = run.getInputs().get("_output_asset_folder");
        final String resolvedAssetFolder = (userAssetFolder != null && !userAssetFolder.isBlank())
                ? userAssetFolder.replace('\\', '/')
                : "runs/" + runId;

        try {
            Files.createDirectories(workspace);
            run.setWorkspacePath(workspace.toString());

            run.setStatus(ModelRunDocument.RunStatus.RUNNING);
            appendLog(run, "INFO", "Starting run: " + run.getModelName());
            appendLog(run, "INFO", "Workspace: " + workspace);
            save(run);

            // ── Try real execution: Python service → CLI → simulation ─────────
            boolean success = tryPythonServiceExecution(run, workspace);
            if (!success) {
                success = tryInvestExecution(run, workspace);
            }
            if (!success) {
                simulateExecution(run, workspace);
            }

            // ── Scan and register output files ────────────────────────────────
            List<ModelRunDocument.OutputFileInfo> outputs = scanOutputFiles(workspace);
            String assetFolder = uploadOutputsToAsset(run, workspace, outputs, resolvedAssetFolder);
            run.setOutputAssetFolder(assetFolder);
            run.setOutputFiles(outputs);
            run.setStatus(ModelRunDocument.RunStatus.COMPLETED);
            appendLog(run, "INFO", "Run completed. " + outputs.size() + " output file(s) generated.");

        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            run.setStatus(ModelRunDocument.RunStatus.FAILED);
            run.setErrorMessage("Interrupted");
            appendLog(run, "ERROR", "Run interrupted.");
        } catch (Exception e) {
            log.error("Model run {} failed", runId, e);
            run.setStatus(ModelRunDocument.RunStatus.FAILED);
            run.setErrorMessage(e.getMessage());
            appendLog(run, "ERROR", e.getMessage());
        } finally {
            run.setUpdatedAt(LocalDateTime.now());
            runRepository.save(run);
        }
    }

    // ── Python service execution ──────────────────────────────────────────────

    /**
     * Calls the GeoSRF Python service (natcap.invest) at {@code /api/invest/run}.
     * Returns {@code true} on success, {@code false} if the service is unavailable
     * or natcap.invest is not installed there.
     */
    private boolean tryPythonServiceExecution(ModelRunDocument run, Path workspace) {
        String modelKey = toInvestKey(run.getModelName());
        String availUrl = pythonServiceUrl + "/api/invest/available";
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3))
                    .version(java.net.http.HttpClient.Version.HTTP_1_1)
                    .build();

            // 1. Quick availability check
            HttpRequest checkReq = HttpRequest.newBuilder()
                    .uri(URI.create(availUrl))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> checkRes = client.send(checkReq, HttpResponse.BodyHandlers.ofString());
            if (checkRes.statusCode() != 200) {
                appendLog(run, "WARN", "Python service not reachable at " + pythonServiceUrl);
                return false;
            }
            // Parse {"available": true/false}
            ObjectMapper mapper = new ObjectMapper();
            boolean investAvailable = mapper.readTree(checkRes.body()).path("available").asBoolean(false);
            if (!investAvailable) {
                appendLog(run, "WARN", "natcap.invest not installed on Python service, skipping.");
                return false;
            }

            // 2. Build args: merge user inputs + workspace_dir
            // Resolve any storage keys (MinIO / local) to absolute local file paths
            Map<String, Object> args = resolveInputsToLocalPaths(run.getInputs(), workspace);
            args.put("workspace_dir", workspace.toAbsolutePath().toString());

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model_key", modelKey);
            body.put("args", args);
            String bodyJson = mapper.writeValueAsString(body);

            appendLog(run, "INFO", "Calling Python InVEST service for model: " + modelKey);
            appendLog(run, "DEBUG", "Request body: " + bodyJson);
            save(run);

            HttpRequest runReq = HttpRequest.newBuilder()
                    .uri(URI.create(pythonServiceUrl + "/api/invest/run"))
                    .timeout(Duration.ofMinutes(60))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson))
                    .build();
            HttpResponse<String> runRes = client.send(runReq, HttpResponse.BodyHandlers.ofString());

            if (runRes.statusCode() == 200) {
                // Forward InVEST logs to run
                mapper.readTree(runRes.body()).path("logs").forEach(l ->
                        appendLog(run, "INVEST", l.asText()));
                save(run);
                return true;
            } else {
                // Service is reachable but returned an error – do NOT fall through to simulation.
                // FastAPI 422 detail is an array; log raw body for full diagnostics.
                String rawBody = runRes.body();
                appendLog(run, "ERROR", "InVEST service returned HTTP " + runRes.statusCode() + ": " + rawBody);
                throw new RuntimeException("InVEST service HTTP " + runRes.statusCode() + ": " + rawBody);
            }
        } catch (java.net.ConnectException | java.net.http.HttpConnectTimeoutException e) {
            appendLog(run, "WARN", "Python service not available (" + e.getMessage() + "), falling back.");
            return false;
        } catch (RuntimeException e) {
            // Re-throw errors from a reachable service (don't simulate on real errors)
            throw e;
        } catch (Exception e) {
            appendLog(run, "WARN", "Python service call failed: " + e.getMessage() + ", falling back.");
            return false;
        }
    }

    // ── InVEST subprocess execution ───────────────────────────────────────────

    /**
     * Attempts to run the model via the {@code invest} CLI.
     * Returns {@code true} if the subprocess was found and launched successfully,
     * {@code false} if invest is not available (fall through to simulation).
     */
    private boolean tryInvestExecution(ModelRunDocument run, Path workspace) {
        // Derive invest model ID: "Annual Water Yield" → "annual_water_yield"
        String modelKey = toInvestKey(run.getModelName());

        // Write args.json
        Path argsFile = workspace.getParent().resolve("args.json");
        try {
            // Strip GeoSRF system fields (prefixed with "_") before writing to InVEST
            Map<String, Object> args = new LinkedHashMap<>();
            run.getInputs().forEach((k, v) -> { if (!k.startsWith("_")) args.put(k, v); });
            args.put("workspace_dir", workspace.toAbsolutePath().toString());
            String json = new com.fasterxml.jackson.databind.ObjectMapper()
                    .writerWithDefaultPrettyPrinter()
                    .writeValueAsString(args);
            Files.writeString(argsFile, json, StandardCharsets.UTF_8);
        } catch (Exception e) {
            appendLog(run, "WARN", "Could not write args.json: " + e.getMessage());
            return false;
        }

        // Try launching invest
        ProcessBuilder pb = new ProcessBuilder(
                "invest", "run", modelKey,
                "--workspace", workspace.toAbsolutePath().toString(),
                "--json", argsFile.toAbsolutePath().toString()
        );
        pb.redirectErrorStream(true);

        try {
            Process process = pb.start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    appendLog(run, "INVEST", line);
                    save(run);
                }
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                appendLog(run, "ERROR", "invest exited with code " + exitCode);
                throw new RuntimeException("invest process returned exit code " + exitCode);
            }
            return true;

        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("CreateProcess") ||
                e.getMessage() != null && e.getMessage().contains("No such file")) {
                appendLog(run, "WARN", "invest CLI not found on PATH, running simulation.");
                return false;
            }
            throw new RuntimeException(e);
        }
    }

    // ── Simulation ────────────────────────────────────────────────────────────

    private void simulateExecution(ModelRunDocument run, Path workspace) throws Exception {
        String[] steps = {
                "Loading model parameters and validating inputs...",
                "Initializing spatial data layers...",
                "Step 1/4: Preprocessing input rasters",
                "Step 2/4: Computing watershed delineation",
                "Step 3/4: Running biophysical analysis",
                "Step 4/4: Aggregating results and writing output files",
        };

        for (String step : steps) {
            appendLog(run, "INFO", step);
            save(run);
            Thread.sleep(1200);
        }

        // Write mock output files
        Files.writeString(
                workspace.resolve("output_summary.csv"),
                "watershed_id,area_ha,service_value_usd\n" +
                "1,240.5,18432.00\n" +
                "2,310.2,24150.75\n" +
                "3,185.9,14320.40\n",
                StandardCharsets.UTF_8);

        Files.writeString(
                workspace.resolve("run_report.txt"),
                run.getModelName() + " — Simulation Output\n" +
                "Run ID   : " + run.getId() + "\n" +
                "Status   : COMPLETED (simulated)\n" +
                "Note     : Install InVEST to run real models.\n",
                StandardCharsets.UTF_8);

        appendLog(run, "INFO", "Simulation complete. Output files written to workspace.");
        save(run);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Recursively scan the workspace directory for output files.
     * InVEST models write output in both the workspace root and sub-directories
     * (e.g. intermediate_outputs/, output/), so a depth-1 scan is insufficient.
     */
    private List<ModelRunDocument.OutputFileInfo> scanOutputFiles(Path workspace) throws Exception {
        List<ModelRunDocument.OutputFileInfo> result = new ArrayList<>();
        if (!Files.exists(workspace)) return result;

        try (var stream = Files.walk(workspace)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                try {
                    String name = p.getFileName().toString();
                    long   size = Files.size(p);
                    String ct   = detectContentType(name);
                    String rel  = workspace.relativize(p).toString().replace('\\', '/');
                    result.add(new ModelRunDocument.OutputFileInfo(name, rel, size, ct));
                } catch (Exception ignored) {}
            });
        }
        return result;
    }

    private String detectContentType(String filename) {
        String lower = filename.toLowerCase();
        if (lower.endsWith(".csv"))                      return "text/csv";
        if (lower.endsWith(".txt") || lower.endsWith(".log")) return "text/plain";
        if (lower.endsWith(".json"))                     return "application/json";
        if (lower.endsWith(".png"))                      return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".tif") || lower.endsWith(".tiff")) return "image/tiff";
        if (lower.endsWith(".shp"))                      return "application/octet-stream";
        if (lower.endsWith(".html"))                     return "text/html";
        return "application/octet-stream";
    }

    /**
     * Upload each output file to the asset store and record the assetKey in OutputFileInfo.
     * @param assetFolder  The virtual folder path in MinIO/asset store to use.
     *                     Comes from the user-supplied {@code _output_asset_folder} system field,
     *                     falling back to {@code "runs/<runId>"}.
     * Returns the asset folder path used for organising the uploads.
     */
    private String uploadOutputsToAsset(ModelRunDocument run, Path workspace,
                                      List<ModelRunDocument.OutputFileInfo> outputs,
                                      String assetFolder) {
        String folderPath = assetFolder;
        for (ModelRunDocument.OutputFileInfo out : outputs) {
            Path localFile = workspace.resolve(out.getRelativePath());
            if (!Files.exists(localFile)) continue;
            try {
                String assetKey = assetService.uploadLocalFile(
                        localFile,
                        out.getName(),
                        out.getContentType(),
                        run.getOwnerEmail(),
                        folderPath);
                out.setAssetKey(assetKey);
                appendLog(run, "INFO", "Output uploaded to assets: " + out.getName() + " → " + assetKey);
            } catch (Exception e) {
                appendLog(run, "WARN", "Could not upload output to assets: " + out.getName() + " (" + e.getMessage() + ")");
                log.warn("Failed to upload output {} to asset store", localFile, e);
            }
        }
        return folderPath;
    }

    private static final java.util.Set<String> FILE_EXTENSIONS = java.util.Set.of(
            ".tif", ".tiff", ".csv", ".gpkg", ".shp", ".json", ".geojson", ".nc", ".img", ".vrt"
    );

    /**
     * For each input value that looks like a storage key (not an absolute path),
     * download from storage to a local "inputs/" folder beside the workspace and
     * replace the value with the absolute local path.
     */
    private Map<String, Object> resolveInputsToLocalPaths(Map<String, String> inputs, Path workspace) {
        Map<String, Object> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : inputs.entrySet()) {
            String key   = entry.getKey();
            String value = entry.getValue();
            // Skip system/reserved fields (prefixed with "_") – they must never be
            // forwarded to InVEST, they are GeoSRF-internal metadata.
            if (key.startsWith("_")) {
                continue;
            }
            if (value == null || value.isBlank()) {
                // Skip entirely – passing null to InVEST causes NoneType errors.
                // InVEST will report the missing required field itself.
                continue;
            }
            // Already an absolute path — pass through as-is
            if (Paths.get(value).isAbsolute()) {
                resolved.put(key, value);
                continue;
            }
            // Only try to resolve values that look like file paths
            String lower = value.toLowerCase();
            boolean isFilePath = FILE_EXTENSIONS.stream().anyMatch(lower::endsWith);
            if (!isFilePath) {
                resolved.put(key, value);
                continue;
            }
            // Download to shared cache dir (keyed by storage key, downloaded once)
            try {
                String filename = Paths.get(value).getFileName().toString();
                Path dest = INPUTS_CACHE.resolve(value).normalize().toAbsolutePath();
                if (!Files.exists(dest)) {
                    Files.createDirectories(dest.getParent());
                    storageService.downloadToLocalFile(value, dest);
                    log.info("Cached input file: {} → {}", value, dest);
                }
                resolved.put(key, dest.toString());
            } catch (Exception e) {
                log.warn("Could not resolve input '{}' = '{}': {}", key, value, e.getMessage());
                resolved.put(key, value);
            }
        }
        return resolved;
    }

    /** "Annual Water Yield" → "annual_water_yield" */
    private String toInvestKey(String modelName) {
        if (modelName == null) return "unknown";
        return modelName.toLowerCase()
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_|_$", "");
    }

    private void appendLog(ModelRunDocument run, String level, String message) {
        String line = String.format("[%s] %-5s %s", LocalDateTime.now().format(TS), level, message);
        run.getLogs().add(line);
    }

    private void save(ModelRunDocument run) {
        run.setUpdatedAt(LocalDateTime.now());
        runRepository.save(run);
    }
}
