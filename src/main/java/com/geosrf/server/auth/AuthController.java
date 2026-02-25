package com.geosrf.server.auth;

import com.geosrf.server.security.JwtUtil;
import com.geosrf.server.user.User;
import com.geosrf.server.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtUtil jwtUtil;

  public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtil jwtUtil) {
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtUtil = jwtUtil;
  }

  public record LoginRequest(@Email String email, @NotBlank String password) {}
  public record RegisterRequest(@Email String email, @NotBlank String name, @NotBlank String password) {}
  public record UserDto(UUID id, String name, String email) {}
  public record AuthResponse(String token, UserDto user) {}

  @PostMapping("/login")
  public ResponseEntity<?> login(@RequestBody @Valid LoginRequest req) {
    User user = userRepository.findByEmail(req.email()).orElse(null);
    if (user == null) return ResponseEntity.status(401).body(Map.of("message", "Invalid credentials"));
    if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) return ResponseEntity.status(401).body(Map.of("message", "Invalid credentials"));
    String token = jwtUtil.generateToken(user.getEmail(), Map.of("uid", user.getId().toString(), "name", user.getName()));
    return ResponseEntity.ok(new AuthResponse(token, new UserDto(user.getId(), user.getName(), user.getEmail())));
  }

  @PostMapping("/register")
  public ResponseEntity<?> register(@RequestBody @Valid RegisterRequest req) {
    if (userRepository.findByEmail(req.email()).isPresent()) {
      return ResponseEntity.status(409).body(Map.of("message", "Email already registered"));
    }
    User u = new User();
    u.setEmail(req.email());
    u.setName(req.name());
    u.setPasswordHash(passwordEncoder.encode(req.password()));
    User saved = userRepository.save(u);
    String token = jwtUtil.generateToken(saved.getEmail(), Map.of("uid", saved.getId().toString(), "name", saved.getName()));
    return ResponseEntity.ok(new AuthResponse(token, new UserDto(saved.getId(), saved.getName(), saved.getEmail())));
  }
}
