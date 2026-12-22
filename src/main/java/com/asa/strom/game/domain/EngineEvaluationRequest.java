package com.asa.strom.game.domain;

public record EngineEvaluationRequest(CampaignLevel level, Circuit circuit, HomeDesign home,
                                     Integer hintsUsed, Double calculationAnswer, Boolean saveOnly) {
}