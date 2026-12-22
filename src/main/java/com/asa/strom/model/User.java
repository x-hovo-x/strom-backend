package com.asa.strom.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

@Document(collection = "users")
public class User {

    @Id
    private String id;

    @Indexed(unique = true)
    private String username;

    private String passwordHash;
    private String displayName;
    @Indexed(unique = true, sparse = true)
    private String email;
    private String preferredLanguage = "de";
    private Set<String> roles = Set.of("USER");
    private Instant emailVerifiedAt;
    private String verificationTokenHash;
    private Instant verificationExpiresAt;
    private Instant verificationLastSentAt;
    private Instant createdAt = Instant.now();

    public User() {}

    public User(String username, String passwordHash, String displayName) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.displayName = (displayName == null || displayName.isBlank()) ? username : displayName;
        this.createdAt = Instant.now();
    }

    public User(String username, String passwordHash, String displayName, String email, String preferredLanguage) {
        this(username, passwordHash, displayName);
        this.email = email;
        this.preferredLanguage = preferredLanguage;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(String preferredLanguage) { this.preferredLanguage = preferredLanguage; }

    public Set<String> getRoles() { return roles == null || roles.isEmpty() ? Set.of("USER") : Set.copyOf(roles); }
    public void setRoles(Set<String> roles) { this.roles = roles == null ? Set.of("USER") : Set.copyOf(roles); }

    public void addRole(String role) {
        Set<String> updated = new LinkedHashSet<>(getRoles());
        updated.add(role);
        roles = Set.copyOf(updated);
    }

    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public void setEmailVerifiedAt(Instant emailVerifiedAt) { this.emailVerifiedAt = emailVerifiedAt; }

    public String getVerificationTokenHash() { return verificationTokenHash; }
    public void setVerificationTokenHash(String verificationTokenHash) { this.verificationTokenHash = verificationTokenHash; }

    public Instant getVerificationExpiresAt() { return verificationExpiresAt; }
    public void setVerificationExpiresAt(Instant verificationExpiresAt) { this.verificationExpiresAt = verificationExpiresAt; }

    public Instant getVerificationLastSentAt() { return verificationLastSentAt; }
    public void setVerificationLastSentAt(Instant verificationLastSentAt) { this.verificationLastSentAt = verificationLastSentAt; }

    public boolean isEmailVerified() { return emailVerifiedAt != null; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}