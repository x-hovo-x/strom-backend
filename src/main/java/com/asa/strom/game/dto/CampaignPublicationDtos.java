package com.asa.strom.game.dto;

import com.asa.strom.game.domain.*;

import java.time.Instant;
import java.util.List;

public final class CampaignPublicationDtos {
    private CampaignPublicationDtos() {
    }

    public record PublishCampaignRequest(long expectedRevision, CampaignContent content) {
    }

    public record CampaignPreviewRequest(CampaignContent content, Integer levelId, Circuit circuit, HomeDesign home,
                                        String activityType, Double activityAnswer, Circuit challenge, Circuit baseline) {
        public CampaignPreviewRequest(CampaignContent content, Integer levelId, Circuit circuit, HomeDesign home) {
            this(content, levelId, circuit, home, null, null, null, null);
        }
    }

    public record CampaignPreviewResponse(Boolean invalid, Boolean complete, List<EngineFailure> failures,
                                          SimulationResult simulation) {
        public static CampaignPreviewResponse from(EngineEvaluationResult result) {
            return new CampaignPreviewResponse(result.invalid(), result.complete(), result.failures(), result.simulation());
        }
    }

    public record CampaignContentResponse(long revision, CampaignContent content, Instant updatedAt) {
        public static CampaignContentResponse from(CampaignPublication publication) {
            return new CampaignContentResponse(publication.revision(), publication.content(), publication.updatedAt());
        }

        public static CampaignContentResponse empty() {
            return new CampaignContentResponse(0, null, null);
        }
    }
}