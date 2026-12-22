package com.asa.strom.game.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ValidationRule(String kind, String type, String componentId, Integer count,
                             Double minCurrent, Double maxCurrent, Object value, Double tolerance,
                             List<String> componentIds, Integer mission, String param, String mode,
                             String code, String from, String to, String targetComponentId, Boolean tripped) {
}