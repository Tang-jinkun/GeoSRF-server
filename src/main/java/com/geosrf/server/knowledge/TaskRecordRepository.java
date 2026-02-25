package com.geosrf.server.knowledge;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
import java.util.List;

public interface TaskRecordRepository extends JpaRepository<TaskRecord, UUID> {
    List<TaskRecord> findByDocumentOrderByCreatedAtDesc(Document document);
}
