package com.asa.strom.dto;

public record VerificationResponse(boolean verified, boolean emailSent, boolean accepted) {
}