package com.asa.strom.game;

import com.asa.strom.game.domain.CampaignContent;
import com.asa.strom.game.domain.Circuit;
import com.asa.strom.game.domain.CircuitComponent;
import com.asa.strom.game.domain.CircuitWire;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignPreviewRequest;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignPreviewResponse;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class CampaignPreviewTest {
    private static CampaignContent campaign;

    @BeforeAll
    static void loadContent() throws IOException {
        campaign = JsonMapper.builder().build().readValue(
            new ClassPathResource("fixtures/campaign.json").getInputStream(), CampaignContent.class);
    }

    @Test
    void validatesDraftWithoutReadingOrWritingCampaignOrProgressStorage() throws IOException {
        MongoTemplate mongo = mock(MongoTemplate.class);
        CampaignPublicationService service = new CampaignPublicationService(mongo, new GameEngine(), new CampaignContentValidator());
        Circuit circuit = new Circuit(List.of(
            new CircuitComponent("source", "battery", 0.0, 0.0, 0, Map.of("voltage", 9)),
            new CircuitComponent("lamp", "bulb", 0.0, 0.0, 0, Map.of("resistance", 100))
        ), List.of(
            new CircuitWire("wire-out", "source:p", "lamp:p"),
            new CircuitWire("wire-return", "lamp:n", "source:n")
        ), null);

        CampaignPreviewResponse result = service.preview(new CampaignPreviewRequest(campaign, 1, circuit, null));

        assertFalse(result.invalid());
        assertNotNull(result.complete());
        assertNotNull(result.simulation());
        verifyNoInteractions(mongo);
    }
}