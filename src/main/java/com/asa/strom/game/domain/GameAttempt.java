package com.asa.strom.game.domain;

import java.util.List;

public record GameAttempt(String submissionId, Boolean completed, Integer stars, Integer xp, Boolean efficient,
                          Integer hintsUsed, Integer timeSec, String attemptedAt, List<String> failures) {
}