package com.geosrf.server.run;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ModelRunRepository extends MongoRepository<ModelRunDocument, String> {
    List<ModelRunDocument> findByModelIdOrderByCreatedAtDesc(String modelId);
}
