package com.geosrf.server.knowledge;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "knowledge_bases")
public class KnowledgeBase {
    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(length = 1000)
    private String description;

    @Column(nullable = false)
    private String tenantId; // For multi-tenancy support

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = true)
    private String retrievalStrategy = "hybrid"; // vector, keyword, hybrid

    @Column(nullable = true)
    private Integer topK = 4;

    @Column(nullable = true)
    private Double scoreThreshold = 0.5;

    @Column(nullable = true)
    private Boolean rerankEnabled = false;

    @Column(nullable = true)
    private String rerankModel = "BAAI/bge-reranker-base";

    // Ingestion Configuration
    @Column(nullable = true)
    private String embeddingModel = "text-embedding-ada-002"; // or local model name

    @Column(nullable = true)
    private String chunkStrategy = "fixed"; // fixed, paragraph, heading, semantic

    @Column(nullable = true)
    private Integer chunkSize = 500;

    @Column(nullable = true)
    private Integer overlap = 50;

    // Getters and Setters
    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public String getRetrievalStrategy() {
        return retrievalStrategy != null ? retrievalStrategy : "hybrid";
    }

    public void setRetrievalStrategy(String retrievalStrategy) {
        this.retrievalStrategy = retrievalStrategy;
    }

    public Integer getTopK() {
        return topK != null ? topK : 4;
    }

    public void setTopK(Integer topK) {
        this.topK = topK;
    }

    public Double getScoreThreshold() {
        return scoreThreshold != null ? scoreThreshold : 0.5;
    }

    public void setScoreThreshold(Double scoreThreshold) {
        this.scoreThreshold = scoreThreshold;
    }

    public Boolean getRerankEnabled() {
        return rerankEnabled != null ? rerankEnabled : false;
    }

    public void setRerankEnabled(Boolean rerankEnabled) {
        this.rerankEnabled = rerankEnabled;
    }

    public String getRerankModel() {
        return rerankModel;
    }

    public void setRerankModel(String rerankModel) {
        this.rerankModel = rerankModel;
    }

    public String getEmbeddingModel() { return embeddingModel; }
    public void setEmbeddingModel(String embeddingModel) { this.embeddingModel = embeddingModel; }

    public String getChunkStrategy() { return chunkStrategy; }
    public void setChunkStrategy(String chunkStrategy) { this.chunkStrategy = chunkStrategy; }

    public Integer getChunkSize() { return chunkSize; }
    public void setChunkSize(Integer chunkSize) { this.chunkSize = chunkSize; }

    public Integer getOverlap() { return overlap; }
    public void setOverlap(Integer overlap) { this.overlap = overlap; }
}
