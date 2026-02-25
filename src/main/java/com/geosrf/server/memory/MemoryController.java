package com.geosrf.server.memory;

import com.geosrf.server.user.User;
import com.geosrf.server.user.UserRepository;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/memories")
public class MemoryController {
  private final MemoryRepository memoryRepository;
  private final UserRepository userRepository;

  public MemoryController(MemoryRepository memoryRepository, UserRepository userRepository) {
    this.memoryRepository = memoryRepository;
    this.userRepository = userRepository;
  }

  public record MemoryRequest(@NotBlank String content, MemoryType type) {}

  @GetMapping
  public ResponseEntity<?> list(@AuthenticationPrincipal UserDetails principal) {
    String email = requireUserEmail(principal);
    User user = userRepository.findByEmail(email).orElse(null);
    if (user == null) return ResponseEntity.status(404).build();
    List<Memory> list = memoryRepository.findByUserOrderByCreatedAtDesc(user);
    return ResponseEntity.ok(list);
  }

  @PostMapping
  public ResponseEntity<?> add(@AuthenticationPrincipal UserDetails principal, @RequestBody MemoryRequest req) {
    String email = requireUserEmail(principal);
    User user = userRepository.findByEmail(email).orElse(null);
    if (user == null) return ResponseEntity.status(404).build();
    Memory m = new Memory();
    m.setUser(user);
    m.setType(req.type());
    m.setContent(req.content());
    memoryRepository.save(m);
    return ResponseEntity.ok(Map.of("id", m.getId()));
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<?> remove(@AuthenticationPrincipal UserDetails principal, @PathVariable("id") String id) {
    String email = requireUserEmail(principal);
    User user = userRepository.findByEmail(email).orElse(null);
    if (user == null) return ResponseEntity.status(404).build();
    memoryRepository.findById(java.util.UUID.fromString(id)).ifPresent(m -> {
      if (m.getUser().getId().equals(user.getId())) {
        memoryRepository.delete(m);
      }
    });
    return ResponseEntity.ok(Map.of("message", "deleted"));
  }

  private String requireUserEmail(UserDetails principal) {
    if (principal == null || principal.getUsername() == null) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
    }
    return principal.getUsername();
  }
}
