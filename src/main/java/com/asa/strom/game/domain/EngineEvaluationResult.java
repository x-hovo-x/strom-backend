package com.asa.strom.game.domain;

import java.util.List;

public record EngineEvaluationResult(Boolean invalid, Boolean complete, List<EngineFailure> failures,
                                     EngineScore score, SimulationResult simulation) {
}