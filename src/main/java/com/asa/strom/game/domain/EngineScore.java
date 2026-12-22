package com.asa.strom.game.domain;

import java.util.List;

public record EngineScore(Integer stars, Integer xp, Boolean efficient, EfficiencyAssessment efficiency) {
    public record RemovableDevice(String id, String type, String room) {
    }

    public record EfficiencyAssessment(Boolean efficient, Integer extraComponents,
                                       List<RemovableDevice> removableDevices, List<String> unusedConnections,
                                       List<String> redundantRules, Boolean limited) {
    }
}