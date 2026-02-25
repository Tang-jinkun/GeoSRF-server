package com.geosrf.server.memory;

import com.geosrf.server.user.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface MemoryRepository extends JpaRepository<Memory, UUID> {
  List<Memory> findByUserOrderByCreatedAtDesc(User user);
}
