package com.geosrf.server.knowledge;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/rag")
public class RagController {

    private final RagService ragService;

    public RagController(RagService ragService) {
        this.ragService = ragService;
    }

    @PostMapping("/debug")
    public ResponseEntity<Map<String, Object>> debug(@RequestBody DebugRequest request) {
        Map<String, Object> retrievalResult = ragService.retrieveAndRerank(
            request.query(), 
            request.kbId(),
            request.retrievalStrategy(),
            request.topK(),
            request.scoreThreshold(),
            request.rerankEnabled(),
            request.rerankModel()
        );
        
        // Mock LLM Answer Generation
        String answer = "Generated answer based on " + retrievalResult.get("count") + " chunks.";
        
        Map<String, Object> response = new HashMap<>(retrievalResult);
        response.put("answer", answer);
        
        return ResponseEntity.ok(response);
    }

    public record DebugRequest(
        String query, 
        UUID kbId,
        String retrievalStrategy,
        Integer topK,
        Double scoreThreshold,
        Boolean rerankEnabled,
        String rerankModel
    ) {}
}
