package com.asa.strom.game.domain;

import java.util.Map;

public record CircuitComponent(String id, String type, Double x, Double y, Integer rotation,
                               Map<String, Object> params) {
}