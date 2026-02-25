package com.geosrf.server.knowledge;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.geosrf.server.service.SseService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/knowledge-bases")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;
    private final SseService sseService;

    public KnowledgeController(KnowledgeService knowledgeService, SseService sseService) {
        this.knowledgeService = knowledgeService;
        this.sseService = sseService;
    }

    @PostMapping
    public ResponseEntity<KnowledgeBase> create(@RequestBody KnowledgeBaseRequest request) {
        // Hardcoded tenantId for now, or get from Auth
        String tenantId = "default-tenant"; 
        return ResponseEntity.ok(knowledgeService.createKnowledgeBase(request.name(), request.description(), tenantId));
    }

    @GetMapping
    public ResponseEntity<List<KnowledgeBase>> list() {
        String tenantId = "default-tenant";
        return ResponseEntity.ok(knowledgeService.listKnowledgeBases(tenantId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<KnowledgeBase> get(@PathVariable UUID id) {
        return ResponseEntity.ok(knowledgeService.getKnowledgeBase(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<KnowledgeBase> update(@PathVariable UUID id, @RequestBody KnowledgeBase request) {
        return ResponseEntity.ok(knowledgeService.updateKnowledgeBase(id, request));
    }

    @PostMapping("/{id}/documents")
    public ResponseEntity<Document> upload(@PathVariable UUID id, @RequestParam("file") MultipartFile file) throws IOException {
        return ResponseEntity.ok(knowledgeService.uploadDocument(id, file));
    }

    @GetMapping("/{id}/documents")
    public ResponseEntity<List<Document>> listDocuments(@PathVariable UUID id) {
        return ResponseEntity.ok(knowledgeService.listDocuments(id));
    }

    @GetMapping(value = "/{id}/documents/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamDocuments(@PathVariable UUID id) {
        return sseService.subscribe(id);
    }

    @GetMapping("/documents/{docId}/chunks")
    public ResponseEntity<Page<ChunkMeta>> listChunks(
            @PathVariable UUID docId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String query) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("sequence").ascending());
        return ResponseEntity.ok(knowledgeService.getDocumentChunks(docId, pageable, query));
    }

    @DeleteMapping("/documents/{docId}")
    public ResponseEntity<Void> deleteDocument(@PathVariable UUID docId) {
        knowledgeService.deleteDocument(docId);
        return ResponseEntity.ok().build();
    }

    public record KnowledgeBaseRequest(String name, String description) {}
}
