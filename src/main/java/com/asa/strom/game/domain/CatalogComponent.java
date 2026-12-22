package com.asa.strom.game.domain;

import org.springframework.data.annotation.Id;

import java.util.List;
import java.util.Map;

public record CatalogComponent(@Id String type, List<String> terminals, Map<String, Object> params,
                               Integer unlockLevel, LocalizedText name, LocalizedText description, String symbol) {
}