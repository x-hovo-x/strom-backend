package com.asa.strom.security;

import java.util.Set;

public record AuthenticatedUser(String userId, String username, Set<String> roles) {
    public AuthenticatedUser(String userId, String username) {
        this(userId, username, Set.of("USER"));
    }
}