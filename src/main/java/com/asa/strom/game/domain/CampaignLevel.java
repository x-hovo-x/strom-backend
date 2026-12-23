package com.asa.strom.game.domain;

import org.springframework.data.annotation.Id;

import java.util.List;
import java.util.Map;

public record CampaignLevel(
    @Id Integer id,
    Integer chapterId,
    String kind,
    Integer difficulty,
    Integer xpReward,
    List<Integer> prerequisites,
    LocalizedText title,
    LocalizedText description,
    LocalizedText instructions,
    LocalizedText objectives,
    List<LocalizedText> hints,
    Map<String, Integer> requiredComponents,
    List<String> availableComponents,
    Circuit starter,
    List<ValidationRule> validationRules,
    String curriculumBand,
    List<String> curriculumTopics,
    List<String> curriculumReferences,
    Calculation calculation,
    Boolean optionalPractice,
    MissionActivities activities
) {
    public CampaignLevel withHints(List<LocalizedText> replacement) {
        return new CampaignLevel(id, chapterId, kind, difficulty, xpReward, prerequisites, title, description,
            instructions, objectives, replacement, requiredComponents, availableComponents, starter,
            validationRules, curriculumBand, curriculumTopics, curriculumReferences, calculation, optionalPractice, activities);
    }

    public CampaignLevel withoutCalculation() {
        return new CampaignLevel(id, chapterId, kind, difficulty, xpReward, prerequisites, title, description,
            instructions, objectives, hints, requiredComponents, availableComponents, starter, validationRules,
            curriculumBand, curriculumTopics, curriculumReferences, null, optionalPractice, activities);
    }
}