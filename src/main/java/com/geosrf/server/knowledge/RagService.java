package com.geosrf.server.knowledge;

import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class RagService {
    private static final Logger logger = LoggerFactory.getLogger(RagService.class);

    private final ChunkMetaRepository chunkMetaRepository;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final RestTemplate restTemplate;

    @Value("${python.service.url:http://localhost:8000}")
    private String pythonServiceUrl;

    public RagService(ChunkMetaRepository chunkMetaRepository, KnowledgeBaseRepository knowledgeBaseRepository) {
        this.chunkMetaRepository = chunkMetaRepository;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.restTemplate = new RestTemplate();
    }

    public Map<String, Object> retrieveAndRerank(
            String query, 
            UUID kbId,
            String strategyOverride,
            Integer topKOverride,
            Double thresholdOverride,
            Boolean rerankOverride,
            String rerankModelOverride
    ) {
        KnowledgeBase kb = knowledgeBaseRepository.findById(kbId)
            .orElseThrow(() -> new IllegalArgumentException("Knowledge Base not found"));

        boolean useRerank = rerankOverride != null ? rerankOverride : (kb.getRerankEnabled() != null ? kb.getRerankEnabled() : false);
        String rerankModel = rerankModelOverride != null ? rerankModelOverride : (kb.getRerankModel() != null ? kb.getRerankModel() : "BAAI/bge-reranker-base");
        int topK = topKOverride != null ? topKOverride : (kb.getTopK() != null ? kb.getTopK() : 5);
        double threshold = thresholdOverride != null ? thresholdOverride : (kb.getScoreThreshold() != null ? kb.getScoreThreshold() : 0.5);
        // strategyOverride can be used if we had multiple strategies implemented

        // 1. Keyword Retrieval (Mock Vector Search)
        // In real scenario, this would call VectorDB
        List<ChunkMeta> initialChunks = chunkMetaRepository.searchByKeyword(kbId, query);
        
        // Limit initial chunks if too many (e.g. 50)
        if (initialChunks.size() > 50) {
            initialChunks = initialChunks.subList(0, 50);
        }

        List<Map<String, Object>> chunkResults = initialChunks.stream()
            .map(c -> {
                Map<String, Object> m = new HashMap<>();
                m.put("content", c.getContent());
                m.put("id", c.getId());
                m.put("docName", c.getDocument().getFilename());
                m.put("documentId", c.getDocument().getId()); // Add documentId
                m.put("score", 0.5); // Default score for keyword match
                return m;
            })
            .collect(Collectors.toList());

        // 2. Rerank
        if (useRerank && !chunkResults.isEmpty()) {
            try {
                List<String> documents = chunkResults.stream()
                    .map(m -> (String) m.get("content"))
                    .collect(Collectors.toList());

                Map<String, Object> requestBody = new HashMap<>();
                requestBody.put("query", query);
                requestBody.put("documents", documents);
                requestBody.put("top_k", topK); // Rerank service handles topK
                requestBody.put("model", rerankModel);

                Map<String, Object> response = restTemplate.postForObject(
                    pythonServiceUrl + "/api/rerank",
                    requestBody,
                    Map.class
                );

                if (response != null && response.containsKey("results")) {
                    List<Map<String, Object>> rerankedResults = (List<Map<String, Object>>) response.get("results");
                    
                    // Map back to original chunks
                    List<Map<String, Object>> finalChunks = new ArrayList<>();
                    for (Map<String, Object> r : rerankedResults) {
                        int index = (int) r.get("index");
                        double score = ((Number) r.get("score")).doubleValue();
                        
                        Map<String, Object> original = chunkResults.get(index);
                        original.put("score", score);
                        finalChunks.add(original);
                    }
                    chunkResults = finalChunks;
                }
            } catch (Exception e) {
                logger.error("Rerank failed", e);
                // Fallback to original chunks
            }
        }

        // Filter by threshold
        chunkResults = chunkResults.stream()
            .filter(c -> ((Number)c.get("score")).doubleValue() >= threshold)
            .collect(Collectors.toList());

        // Limit to topK (if not reranked, or double check)
        if (chunkResults.size() > topK) {
            chunkResults = chunkResults.subList(0, topK);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("query", query);
        result.put("chunks", chunkResults);
        result.put("count", chunkResults.size());
        
        return result;
    }
}