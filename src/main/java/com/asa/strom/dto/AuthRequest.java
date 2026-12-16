package com.asa.strom.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AuthRequest(
    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 32, message = "Username must be 3-32 characters")
    String username,

    @NotBlank(message = "Password is required")
    @Size(min = 4, max = 64, message = "Password must be at least 4 characters")
    String password,

    String displayName
) {}