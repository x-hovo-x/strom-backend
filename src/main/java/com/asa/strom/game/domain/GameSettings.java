package com.asa.strom.game.domain;

import org.springframework.data.annotation.Id;

public record GameSettings(@Id String id, String language, String updatedAt) {
}