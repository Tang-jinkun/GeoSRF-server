package com.geosrf.server.catalog;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface InvestModelCatalogRepository extends MongoRepository<InvestModelDocument, String> {
    boolean existsByName(String name);
    List<InvestModelDocument> findByProvider(String provider);
}
