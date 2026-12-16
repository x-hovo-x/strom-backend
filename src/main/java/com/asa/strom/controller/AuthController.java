package com.asa.strom.controller;

import com.asa.strom.dto.AuthRequest;
import com.asa.strom.dto.AuthResponse;
import com.asa.strom.model.User;
import com.asa.strom.repository.UserRepository;
import com.asa.strom.security.AuthenticatedUser;
import com.asa.strom.security.JwtService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthController(
        UserRepository userRepository,
        PasswordEncoder passwordEncoder,
        JwtService jwtService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody AuthRequest request) {
        String normalizedUsername = request.username().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This username is already taken");
        }

        User user = new User(
            normalizedUsername,
            passwordEncoder.encode(request.password()),
            request.displayName() != null ? request.displayName().trim() : request.username().trim()
        );
        user = userRepository.save(user);

        String token = jwtService.generateToken(user.getId(), user.getUsername());
        return new AuthResponse(token, user.getId(), user.getUsername(), user.getDisplayName());
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody AuthRequest request) {
        String normalizedUsername = request.username().trim().toLowerCase(Locale.ROOT);

        User user = userRepository.findByUsername(normalizedUsername)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }

        String token = jwtService.generateToken(user.getId(), user.getUsername());
        return new AuthResponse(token, user.getId(), user.getUsername(), user.getDisplayName());
    }

    @GetMapping("/me")
    public Map<String, String> me(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        User user = userRepository.findById(currentUser.userId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        return Map.of(
            "userId", user.getId(),
            "username", user.getUsername(),
            "displayName", user.getDisplayName()
        );
    }
}