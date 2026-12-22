package com.asa.strom.game.dto;

import com.asa.strom.game.domain.CampaignContent;
import com.asa.strom.game.domain.CampaignPublication;

import java.time.Instant;

public final class CampaignPublicationDtos {
    private CampaignPublicationDtos() {
    }

    public record PublishCampaignRequest(long expectedRevision, CampaignContent content) {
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