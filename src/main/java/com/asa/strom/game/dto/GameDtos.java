package com.asa.strom.game.dto;

import com.asa.strom.game.domain.*;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

public final class GameDtos {
    private GameDtos() {
    }

    public record SettingsResponse(String language) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProgressResponse(Integer levelId, Boolean completed, Integer stars, Integer xp, Integer attempts,
                                   Integer totalHintsUsed, Boolean totalHintsKnown, Boolean bestHintsKnown,
                                   Integer hintsUsed, Integer bestHintsUsed, Integer bestTimeSec,
                                   String completedAt, String updatedAt, List<GameAttempt> recentAttempts) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ResultResponse(Integer levelId, Boolean completed, Integer stars, Integer xp, Integer attempts,
                                 Integer totalHintsUsed, Boolean totalHintsKnown, Boolean bestHintsKnown,
                                 Integer hintsUsed, Integer bestHintsUsed, Integer bestTimeSec,
                                 String completedAt, String updatedAt, List<GameAttempt> recentAttempts,
                                 Boolean valid, GameAttempt attempt) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SavedCircuitResponse(String id, String clientId, String title, String mode, Integer levelId,
                                       Circuit circuit, HomeDesign home, String createdAt, String updatedAt) {
    }

    public record LevelResponse(Integer id, Integer chapterId, String kind, Integer difficulty, Integer xpReward,
                                List<Integer> prerequisites, LocalizedText title, LocalizedText description,
                                LocalizedText instructions, LocalizedText objectives, List<LocalizedText> hints,
                                Map<String, Integer> requiredComponents, List<String> availableComponents,
                                Circuit starter, List<ValidationRule> validationRules, String curriculumBand,
                                List<String> curriculumTopics, List<String> curriculumReferences,
                                Calculation calculation, MissionActivities activities) {
        public static LevelResponse from(CampaignLevel level) {
            return new LevelResponse(level.id(), level.chapterId(), level.kind(), level.difficulty(), level.xpReward(),
                level.prerequisites(), level.title(), level.description(), level.instructions(), level.objectives(),
                level.hints(), level.requiredComponents(), level.availableComponents(), level.starter(),
                level.validationRules(), level.curriculumBand(), level.curriculumTopics(), level.curriculumReferences(),
                level.calculation(), level.activities());
        }
    }

    public record ComponentResponse(String type, List<String> terminals, Map<String, Object> params,
                                    Integer unlockLevel, LocalizedText name, LocalizedText description, String symbol) {
        public static ComponentResponse from(CatalogComponent component) {
            return new ComponentResponse(component.type(), component.terminals(), component.params(),
                component.unlockLevel(), component.name(), component.description(), component.symbol());
        }
    }
}