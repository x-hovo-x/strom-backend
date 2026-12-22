package com.asa.strom.dto;

public record AuthResponse(
    String token,
    String userId,
    String username,
    String displayName,
    String email,
    boolean emailVerified
) {}