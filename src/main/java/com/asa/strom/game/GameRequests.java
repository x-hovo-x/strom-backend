package com.asa.strom.game;

import com.asa.strom.game.domain.Circuit;
import com.asa.strom.game.domain.HomeDesign;
import jakarta.validation.constraints.*;

import java.util.List;

public final class GameRequests {

    private GameRequests() {}

    public record Settings(@NotNull @Pattern(regexp = "de|en|ru") String language) {}

    public record Result(
        @NotNull @Min(1) @Max(100) Integer levelId,
        @NotNull Circuit circuit,
        HomeDesign home,
        @Min(0) @Max(1000) int hintsUsed,
        @Min(1) @Max(604800) int timeSec,
        Double calculationAnswer,
        @Pattern(regexp = "[A-Za-z0-9_-]{1,80}") String submissionId,
        @Size(max = 3) List<ActivityEvidence> activities
    ) {}

    public record ActivityEvidence(
        @Pattern(regexp = "connect|repair|calculate") String type,
        Circuit challenge,
        Circuit solution,
        Double answer
    ) {}

    public record Validate(
        @NotNull @Min(1) @Max(100) Integer levelId,
        @NotNull Circuit circuit,
        HomeDesign home,
        @Min(0) @Max(1000) int hintsUsed,
        Double calculationAnswer,
        @Pattern(regexp = "connect|repair|calculate|complete") String activityType,
        Double activityAnswer,
        Circuit challenge,
        Circuit baseline,
        @Size(max = 3) List<ActivityEvidence> activities
    ) {}

    public record SaveCircuit(
        @Size(max = 80) String id,
        @Pattern(regexp = "[A-Za-z0-9_-]{1,80}") String clientId,
        @Pattern(regexp = "circuit|home") String mode,
        @NotBlank @Size(max = 100) String title,
        @Min(1) @Max(100) Integer levelId,
        @NotNull Circuit circuit,
        HomeDesign home
    ) {}
}