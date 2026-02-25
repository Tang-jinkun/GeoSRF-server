package com.geosrf.server.knowledge;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface KnowledgeBaseRepository extends JpaRepository<KnowledgeBase, UUID> {
    List<KnowledgeBase> findByTenantIdOrderByCreatedAtDesc(String tenantId);
}
