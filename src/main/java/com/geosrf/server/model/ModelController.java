package com.geosrf.server.model;

import com.geosrf.server.catalog.InvestModelCatalogService;
import com.geosrf.server.catalog.InvestModelDocument;
import com.geosrf.server.catalog.ModelSuiteDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/models")
public class ModelController {

    @Autowired
    private InvestModelCatalogService catalogService;

    @GetMapping
    public List<InvestModelDocument> getAllModels() {
        return catalogService.getAllModels();
    }

    @GetMapping("/{id}")
    public ResponseEntity<InvestModelDocument> getModelById(@PathVariable String id) {
        return catalogService.getModelById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // ── Suite endpoints ──────────────────────────────────────────────────────

    @GetMapping("/suites")
    public List<ModelSuiteDTO> getModelSuites() {
        return catalogService.getModelSuites();
    }

    @GetMapping("/suites/{suiteId}/models")
    public List<InvestModelDocument> getModelsBySuite(@PathVariable String suiteId) {
        return catalogService.getModelsByProvider(suiteId);
    }
}
