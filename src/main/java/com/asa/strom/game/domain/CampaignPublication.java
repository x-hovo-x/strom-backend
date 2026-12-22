package com.asa.strom.game.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "game_campaign")
public record CampaignPublication(
    @Id String id,
    long revision,
    CampaignContent content,
    Instant updatedAt,
    String updatedBy
) {
}