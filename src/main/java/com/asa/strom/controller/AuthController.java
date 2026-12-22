package com.asa.strom.controller;

import com.asa.strom.dto.*;
import com.asa.strom.model.User;
import com.asa.strom.observability.LoginTimingContext;
import com.asa.strom.observability.LoginTimingFilter;
import com.asa.strom.repository.UserRepository;
import com.asa.strom.security.AuthenticatedUser;
import com.asa.strom.security.JwtService;
import com.asa.strom.service.EmailVerificationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final EmailVerificationService emailVerificationService;

    public AuthController(
        UserRepository userRepository,
        PasswordEncoder passwordEncoder,
        JwtService jwtService,
        EmailVerificationService emailVerificationService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.emailVerificationService = emailVerificationService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public VerificationResponse register(@Valid @RequestBody RegistrationRequest request) {
        String normalizedUsername = request.username().trim().toLowerCase(Locale.ROOT);
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This username is already taken");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This email is already in use");
        }

        User user = new User(
            normalizedUsername,
            passwordEncoder.encode(request.password()),
            request.displayName() != null ? request.displayName().trim() : request.username().trim(),
            normalizedEmail,
            language(request.language())
        );
        try {
            user = userRepository.save(user);
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This username or email is already in use");
        }
        EmailVerificationService.Dispatch dispatch = emailVerificationService.sendVerification(user.getId());
        return new VerificationResponse(false, dispatch.sent(), true);
    }

    @PostMapping("/login")
    public AuthResponse login(
        @Valid @RequestBody AuthRequest request,
        HttpServletRequest servletRequest,
        HttpServletResponse servletResponse
    ) {
        LoginTimingContext timing = LoginTimingContext.from(servletRequest);
        if (timing != null) timing.startController();
        try {
            String normalizedUsername = request.username().trim().toLowerCase(Locale.ROOT);
            Optional<User> found;
            long lookupStartedAt = System.nanoTime();
            try {
                found = userRepository.findByUsername(normalizedUsername);
            } finally {
                if (timing != null) timing.recordUserLookup(System.nanoTime() - lookupStartedAt);
            }
            if (found.isEmpty()) {
                if (timing != null) timing.setOutcome("invalid_credentials");
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
            }
            User user = found.get();

            boolean passwordMatches;
            long passwordStartedAt = System.nanoTime();
            try {
                passwordMatches = passwordEncoder.matches(request.password(), user.getPasswordHash());
            } finally {
                if (timing != null) timing.recordPasswordCheck(System.nanoTime() - passwordStartedAt);
            }
            if (!passwordMatches) {
                if (timing != null) timing.setOutcome("invalid_credentials");
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
            }

            long verificationStartedAt = System.nanoTime();
            boolean emailVerified;
            try {
                emailVerified = user.isEmailVerified();
            } finally {
                if (timing != null) timing.recordVerificationCheck(System.nanoTime() - verificationStartedAt);
            }
            if (!emailVerified) {
                if (timing != null) timing.setOutcome("email_verification_required");
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "EMAIL_VERIFICATION_REQUIRED");
            }

            String token;
            long tokenStartedAt = System.nanoTime();
            try {
                token = jwtService.generateToken(user.getId(), user.getUsername());
            } finally {
                if (timing != null) timing.recordTokenCreation(System.nanoTime() - tokenStartedAt);
            }
            if (timing != null) timing.setOutcome("success");
            return authResponse(token, user);
        } catch (RuntimeException exception) {
            if (timing != null && "not_handled".equals(timing.outcome())) {
                timing.setOutcome(exception instanceof ResponseStatusException ? "rejected" : "server_error");
            }
            throw exception;
        } finally {
            if (timing != null) {
                timing.finishController();
                servletResponse.setHeader("Server-Timing", LoginTimingFilter.serverTiming(timing));
            }
        }
    }

    @PostMapping("/verify")
    public VerificationResponse verify(@Valid @RequestBody VerificationRequest request) {
        if (!emailVerificationService.verify(request.token())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_OR_EXPIRED_VERIFICATION_TOKEN");
        }
        return new VerificationResponse(true, false, true);
    }

    @PostMapping("/verification/resend")
    public VerificationResponse resend(@Valid @RequestBody VerificationCredentialsRequest request) {
        User user = credentialUser(request.username(), request.password());
        if (user.isEmailVerified()) return new VerificationResponse(true, false, true);
        EmailVerificationService.Dispatch dispatch = emailVerificationService.sendVerification(user.getId());
        if (dispatch.cooldown()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "VERIFICATION_COOLDOWN");
        }
        return new VerificationResponse(false, dispatch.sent(), true);
    }

    @PostMapping("/email/attach")
    public VerificationResponse attachEmail(@Valid @RequestBody AttachEmailRequest request) {
        User user = credentialUser(request.username(), request.password());
        if (user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "EMAIL_ALREADY_VERIFIED");
        }
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (user.getEmail() != null && !user.getEmail().equals(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "EMAIL_CANNOT_BE_REPLACED");
        }
        if (user.getEmail() == null) {
            if (userRepository.existsByEmail(normalizedEmail)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This email is already in use");
            }
            try {
                boolean attached = emailVerificationService.attachEmail(user.getId(), normalizedEmail, language(request.language()));
                if (!attached) {
                    User current = userRepository.findById(user.getId()).orElse(null);
                    if (current == null || !normalizedEmail.equals(current.getEmail())) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "An email is already attached to this account");
                    }
                    user = current;
                } else {
                    user = userRepository.findById(user.getId()).orElseThrow();
                }
            } catch (DuplicateKeyException exception) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This email is already in use");
            }
        }
        EmailVerificationService.Dispatch dispatch = emailVerificationService.sendVerification(user.getId());
        if (dispatch.cooldown()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "VERIFICATION_COOLDOWN");
        }
        return new VerificationResponse(false, dispatch.sent(), true);
    }

    @GetMapping("/me")
    public Map<String, Object> me(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        User user = userRepository.findById(currentUser.userId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        return Map.of(
            "userId", user.getId(),
            "username", user.getUsername(),
            "displayName", user.getDisplayName(),
            "emailVerified", user.isEmailVerified(),
            "roles", user.getRoles()
        );
    }

    private User credentialUser(String username, String password) {
        String normalizedUsername = username.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByUsername(normalizedUsername)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password"));
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
        return user;
    }

    private static String language(String language) {
        if (language == null || language.isBlank()) return "de";
        String normalized = language.trim().toLowerCase(Locale.ROOT);
        if (!List.of("de", "en", "ru").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported language");
        }
        return normalized;
    }

    private static AuthResponse authResponse(String token, User user) {
        return new AuthResponse(token, user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(),
            user.isEmailVerified(), user.getRoles());
    }
}