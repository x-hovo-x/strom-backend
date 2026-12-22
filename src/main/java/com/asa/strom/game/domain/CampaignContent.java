package com.asa.strom.game.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CampaignContent(Integer schemaVersion, List<CampaignChapter> chapters,
                              List<CampaignLevel> levels, List<CurriculumReference> curriculumReferences) {
}