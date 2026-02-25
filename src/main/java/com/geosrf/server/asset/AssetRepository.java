package com.geosrf.server.asset;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AssetRepository extends JpaRepository<Asset, UUID> {
    Optional<Asset> findByS3Key(String s3Key);
    List<Asset> findAllByOrderByCreatedAtDesc();
    List<Asset> findByUserIdOrderByCreatedAtDesc(UUID userId);
    List<Asset> findByUserIsNullOrderByCreatedAtDesc();
}
