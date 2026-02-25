package com.geosrf.server.knowledge;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ChunkMetaRepository extends JpaRepository<ChunkMeta, UUID> {
    List<ChunkMeta> findByDocument(Document document);
    Page<ChunkMeta> findByDocument(Document document, Pageable pageable);
    
    Page<ChunkMeta> findByDocumentAndContentContaining(Document document, String content, Pageable pageable);

    @Query("SELECT c FROM ChunkMeta c WHERE c.document.knowledgeBase.id = :kbId AND (c.content LIKE %:query% OR c.metadata LIKE %:query%)")
    List<ChunkMeta> searchByKeyword(@Param("kbId") UUID kbId, @Param("query") String query);
}
