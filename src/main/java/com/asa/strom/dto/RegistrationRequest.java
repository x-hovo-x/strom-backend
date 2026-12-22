package com.asa.strom.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegistrationRequest(
    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 32, message = "Username must be 3-32 characters")
    @Pattern(regexp = "[A-Za-z0-9_]+", message = "Username may contain letters, numbers and underscores only")
    String username,

    @NotBlank(message = "Password is required")
    @Size(min = 4, max = 64, message = "Password must be at least 4 characters")
    String password,

    @NotBlank(message = "Email is required")
    @Email(message = "Enter a valid email address")
    @Size(max = 254, message = "Email must be at most 254 characters")
    String email,

    @Size(max = 60, message = "Display name must be at most 60 characters")
    String displayName,

    String language
) {}