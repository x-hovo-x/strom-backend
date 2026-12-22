package com.asa.strom.dto;

import java.util.Set;

public record AuthResponse(
    String token,
    String userId,
    String username,
    String displayName,
    String email,
    boolean emailVerified,
    Set<String> roles
) {}