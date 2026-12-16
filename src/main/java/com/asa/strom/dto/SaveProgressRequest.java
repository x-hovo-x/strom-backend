package com.asa.strom.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record SaveProgressRequest(
    boolean completed,

    @Min(value = 0, message = "Stars must be between 0 and 3")
    @Max(value = 3, message = "Stars must be between 0 and 3")
    int stars,

    @Min(value = 1, message = "Time must be positive")
    Integer timeSec
) {}