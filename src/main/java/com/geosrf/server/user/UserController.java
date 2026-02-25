package com.geosrf.server.user;

import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/user")
public class UserController {
  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;

  public UserController(UserRepository userRepository, PasswordEncoder passwordEncoder) {
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
  }

  public record PasswordChangeRequest(@NotBlank String currentPassword, @NotBlank String newPassword, @NotBlank String confirmPassword) {}

  @GetMapping("/me")
  public ResponseEntity<?> me(@AuthenticationPrincipal UserDetails principal) {
    User user = userRepository.findByEmail(principal.getUsername()).orElse(null);
    if (user == null) return ResponseEntity.status(404).build();
    return ResponseEntity.ok(Map.of("id", user.getId(), "email", user.getEmail(), "name", user.getName()));
  }

  @PostMapping("/password")
  public ResponseEntity<?> changePassword(@AuthenticationPrincipal UserDetails principal, @RequestBody PasswordChangeRequest req) {
    if (!req.newPassword().equals(req.confirmPassword())) return ResponseEntity.badRequest().body(Map.of("message", "Passwords mismatch"));
    User user = userRepository.findByEmail(principal.getUsername()).orElse(null);
    if (user == null) return ResponseEntity.status(404).build();
    if (!passwordEncoder.matches(req.currentPassword(), user.getPasswordHash())) return ResponseEntity.status(400).body(Map.of("message", "Invalid current password"));
    user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
    userRepository.save(user);
    return ResponseEntity.ok(Map.of("message", "Password updated"));
  }
}
