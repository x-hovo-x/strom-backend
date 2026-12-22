package com.asa.strom.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VerificationCredentialsRequest(
    @NotBlank @Size(min = 3, max = 32) String username,
    @NotBlank @Size(min = 4, max = 64) String password
) {}