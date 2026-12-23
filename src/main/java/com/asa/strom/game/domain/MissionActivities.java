package com.asa.strom.game.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MissionActivities(MissionActivity connect, MissionActivity repair, MissionCalculation calculate) {
    public boolean completeSet() {
        return connect != null && repair != null && calculate != null;
    }

    public record MissionActivity(LocalizedText title, LocalizedText instructions, List<LocalizedText> hints, String fault) {
    }

    public record MissionCalculation(LocalizedText title, LocalizedText prompt, String formula, String unit,
                                     Double answer, Double tolerance, Map<String, Double> values,
                                     List<LocalizedText> hints) {
    }
}