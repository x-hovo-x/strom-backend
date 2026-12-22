package com.asa.strom.game.domain;

import java.util.Map;

public record EngineFailure(String code, Map<String, Object> params) {
}