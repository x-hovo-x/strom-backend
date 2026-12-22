package com.asa.strom.game.domain;

import org.springframework.data.annotation.Id;

import java.util.List;

public record GameProgress(@Id String id, String userId, Integer levelId, Boolean completed, Integer stars,
                           Integer xp, Integer attempts, Integer totalHintsUsed, Boolean totalHintsKnown,
                           Boolean bestHintsKnown, Integer hintsUsed, Integer bestHintsUsed, Integer bestTimeSec,
                           String completedAt, String updatedAt, List<GameAttempt> recentAttempts,
                           List<String> processedSubmissionIds) {
}