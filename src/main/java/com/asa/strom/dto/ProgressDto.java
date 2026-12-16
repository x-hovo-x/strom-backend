package com.asa.strom.dto;

import com.asa.strom.model.LevelProgress;

import java.time.Instant;

public record ProgressDto(
    int levelId,
    boolean completed,
    int stars,
    Integer bestTimeSec,
    Instant updatedAt
) {
    public static ProgressDto from(LevelProgress entity) {
        return new ProgressDto(
            entity.getLevelId(),
            entity.isCompleted(),
            entity.getStars(),
            entity.getBestTimeSec(),
            entity.getUpdatedAt()
        );
    }
}