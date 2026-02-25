package com.geosrf.server.knowledge;

import com.geosrf.server.storage.StorageService;
import com.geosrf.server.service.SseService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class KnowledgeService {

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final DocumentRepository documentRepository;
    private final TaskRecordRepository taskRecordRepository;
    private final ChunkMetaRepository chunkMetaRepository;
    private final StorageService storageService;
    private final SseService sseService;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${python-service.url}")
    private String pythonServiceUrl;

    public KnowledgeService(KnowledgeBaseRepository knowledgeBaseRepository,
                            DocumentRepository documentRepository,
                            TaskRecordRepository taskRecordRepository,
                            ChunkMetaRepository chunkMetaRepository,
                            StorageService storageService,
                            SseService sseService) {
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.documentRepository = documentRepository;
        this.taskRecordRepository = taskRecordRepository;
        this.chunkMetaRepository = chunkMetaRepository;
        this.storageService = storageService;
        this.sseService = sseService;
        this.restTemplate = new RestTemplate();
    }

    public KnowledgeBase createKnowledgeBase(String name, String description, String tenantId) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setName(name);
        kb.setDescription(description);
        kb.setTenantId(tenantId);
        return knowledgeBaseRepository.save(kb);
    }

    public List<KnowledgeBase> listKnowledgeBases(String tenantId) {
        return knowledgeBaseRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    public KnowledgeBase getKnowledgeBase(UUID id) {
        return knowledgeBaseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Knowledge Base not found"));
    }

    public KnowledgeBase updateKnowledgeBase(UUID id, KnowledgeBase config) {
        KnowledgeBase kb = getKnowledgeBase(id);
        if (config.getName() != null) kb.setName(config.getName());
        if (config.getDescription() != null) kb.setDescription(config.getDescription());
        if (config.getRetrievalStrategy() != null) kb.setRetrievalStrategy(config.getRetrievalStrategy());
        if (config.getTopK() != null) kb.setTopK(config.getTopK());
        if (config.getScoreThreshold() != null) kb.setScoreThreshold(config.getScoreThreshold());
        if (config.getRerankEnabled() != null) kb.setRerankEnabled(config.getRerankEnabled());
        if (config.getRerankModel() != null) kb.setRerankModel(config.getRerankModel());
        if (config.getEmbeddingModel() != null) kb.setEmbeddingModel(config.getEmbeddingModel());
        if (config.getChunkStrategy() != null) kb.setChunkStrategy(config.getChunkStrategy());
        if (config.getChunkSize() != null) kb.setChunkSize(config.getChunkSize());
        if (config.getOverlap() != null) kb.setOverlap(config.getOverlap());
        return knowledgeBaseRepository.save(kb);
    }

    public Document uploadDocument(UUID kbId, MultipartFile file) throws IOException {
        KnowledgeBase kb = knowledgeBaseRepository.findById(kbId)
                .orElseThrow(() -> new IllegalArgumentException("Knowledge Base not found"));

        String key = storageService.store(file, "knowledge-bases/" + kbId);

        Document doc = new Document();
        doc.setKnowledgeBase(kb);
        doc.setFilename(file.getOriginalFilename());
        doc.setS3Key(key);
        doc.setStatus(DocumentStatus.UPLOADING);
        doc.setChunkCount(0);
        
        documentRepository.save(doc);

        // Create Task
        TaskRecord task = new TaskRecord();
        task.setDocument(doc);
        task.setTaskType("PROCESS_DOCUMENT");
        task.setStatus("PENDING");
        taskRecordRepository.save(task);

        // Call Python Processing
        callPythonProcessing(doc);

        sseService.notify(kbId, doc);

        return doc;
    }

    private void callPythonProcessing(Document doc) {
        new Thread(() -> {
            try {
                // Get absolute file path
                Resource resource = storageService.getResource(doc.getS3Key());
                String absolutePath = resource.getFile().getAbsolutePath();

                // Prepare request
                Map<String, Object> request = new HashMap<>();
                request.put("file_path", absolutePath);
                
                // Use KB config for ingestion
                KnowledgeBase kb = doc.getKnowledgeBase();
                request.put("chunk_size", kb.getChunkSize() != null ? kb.getChunkSize() : 500);
                request.put("chunk_overlap", kb.getOverlap() != null ? kb.getOverlap() : 50);
                request.put("chunk_strategy", kb.getChunkStrategy() != null ? kb.getChunkStrategy() : "fixed");
                request.put("embedding_model", kb.getEmbeddingModel() != null ? kb.getEmbeddingModel() : "text-embedding-ada-002");
                request.put("parser_type", "auto");

                // Update status to PARSING
                doc.setStatus(DocumentStatus.PARSING);
                documentRepository.save(doc);
                sseService.notify(doc.getKnowledgeBase().getId(), doc);

                // Call Python API
                String url = pythonServiceUrl + "/api/process";
                Map<String, Object> response = restTemplate.postForObject(url, request, Map.class);

                if (response != null && "success".equals(response.get("status"))) {
                    // Update status to COMPLETED
                    doc.setStatus(DocumentStatus.COMPLETED);
                    
                    if (response.containsKey("chunks_count")) {
                        doc.setChunkCount((Integer) response.get("chunks_count"));
                    }

                    // Save chunks to database
                    if (response.containsKey("chunks")) {
                        try {
                            List<Map<String, Object>> chunksData = (List<Map<String, Object>>) response.get("chunks");
                            int sequence = 0;
                            for (Map<String, Object> chunkData : chunksData) {
                                ChunkMeta chunk = new ChunkMeta();
                                chunk.setDocument(doc);
                                chunk.setContent((String) chunkData.get("content"));
                                // Truncate content if too long for DB (though we set length=4000)
                                if (chunk.getContent().length() > 4000) {
                                    chunk.setContent(chunk.getContent().substring(0, 4000));
                                }
                                
                                // Handle metadata
                                if (chunkData.containsKey("metadata")) {
                                    chunk.setMetadata(objectMapper.writeValueAsString(chunkData.get("metadata")));
                                }
                                
                                chunk.setVectorId((String) chunkData.get("vector_id")); // Assuming Python returns this or we generate it
                                chunk.setSequence(sequence++);
                                chunkMetaRepository.save(chunk);
                            }
                        } catch (Exception e) {
                            System.err.println("Failed to save chunks: " + e.getMessage());
                            // Don't fail the whole process, but log it
                        }
                    }
                    
                    documentRepository.save(doc);
                    sseService.notify(doc.getKnowledgeBase().getId(), doc);

                    // Update Task
                    List<TaskRecord> tasks = taskRecordRepository.findByDocumentOrderByCreatedAtDesc(doc);
                    if (!tasks.isEmpty()) {
                        TaskRecord t = tasks.get(0);
                        t.setStatus("SUCCESS");
                        t.setFinishedAt(java.time.Instant.now());
                        taskRecordRepository.save(t);
                    }
                } else {
                    handleFailure(doc, "Python service returned error or invalid response");
                }

            } catch (Exception e) {
                e.printStackTrace();
                handleFailure(doc, e.getMessage());
            }
        }).start();
    }

    private void handleFailure(Document doc, String errorMessage) {
        doc.setStatus(DocumentStatus.FAILED);
        documentRepository.save(doc);
        sseService.notify(doc.getKnowledgeBase().getId(), doc);
        
        List<TaskRecord> tasks = taskRecordRepository.findByDocumentOrderByCreatedAtDesc(doc);
        if (!tasks.isEmpty()) {
            TaskRecord t = tasks.get(0);
            t.setStatus("FAILED");
            t.setErrorMessage(errorMessage);
            t.setFinishedAt(java.time.Instant.now());
            taskRecordRepository.save(t);
        }
    }

    public List<Document> listDocuments(UUID kbId) {
        KnowledgeBase kb = knowledgeBaseRepository.findById(kbId)
                .orElseThrow(() -> new IllegalArgumentException("Knowledge Base not found"));
        return documentRepository.findByKnowledgeBaseOrderByCreatedAtDesc(kb);
    }
    
    public Page<ChunkMeta> getDocumentChunks(UUID docId, Pageable pageable, String query) {
        Document doc = documentRepository.findById(docId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found"));
        
        if (query != null && !query.trim().isEmpty()) {
            return chunkMetaRepository.findByDocumentAndContentContaining(doc, query, pageable);
        }
        return chunkMetaRepository.findByDocument(doc, pageable);
    }

    public List<ChunkMeta> getDocumentChunks(UUID docId) {
        Document doc = documentRepository.findById(docId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found"));
        return chunkMetaRepository.findByDocument(doc);
    }

    @org.springframework.transaction.annotation.Transactional
    public void deleteDocument(UUID docId) {
        Document doc = documentRepository.findById(docId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found"));
        
        // Delete related chunks
        // In real implementation with VectorDB, we should also delete vectors here
        List<ChunkMeta> chunks = chunkMetaRepository.findByDocument(doc);
        chunkMetaRepository.deleteAll(chunks);

        // Delete related tasks
        List<TaskRecord> tasks = taskRecordRepository.findByDocumentOrderByCreatedAtDesc(doc);
        taskRecordRepository.deleteAll(tasks);

        // Delete file from storage
        storageService.delete(doc.getS3Key());

        // Delete document record
        documentRepository.delete(doc);
    }
}
