package com.asa.strom.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record SyncProgressItem(
    @Min(1) @Max(100) int levelId,
    boolean completed,
    @Min(0) @Max(3) int stars,
    @Min(1) Integer bestTimeSec
) {}