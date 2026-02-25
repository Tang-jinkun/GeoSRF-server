package com.geosrf.server.model;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface ModelParameterRepository extends JpaRepository<ModelParameter, UUID> {
}
