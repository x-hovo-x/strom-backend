package com.asa.strom.game.domain;

import org.springframework.data.annotation.Id;

public record SavedCircuit(@Id String id, String userId, String clientId, String title, String mode,
                           Integer levelId, Circuit circuit, HomeDesign home, String createdAt, String updatedAt) {
}