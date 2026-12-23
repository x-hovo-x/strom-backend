package com.asa.strom.game;

import com.asa.strom.game.domain.*;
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

import static org.junit.jupiter.api.Assertions.*;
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

        CampaignContent content = new CampaignContent(campaign.schemaVersion(), campaign.chapters(),
            campaign.levels().stream().map(CampaignPreviewTest::withActivities).toList(), campaign.curriculumReferences());
        CampaignPreviewResponse result = service.preview(new CampaignPreviewRequest(content, 1, circuit, null,
            "calculate", 4.5, null, null));

        assertFalse(result.invalid());
        assertNotNull(result.complete());
        assertTrue(result.complete());
        assertNull(result.simulation());
        verifyNoInteractions(mongo);
    }

    private static CampaignLevel withActivities(CampaignLevel level) {
        LocalizedText title = new LocalizedText("Aktivität", "Activity", "Задание");
        LocalizedText prompt = new LocalizedText("Berechne den Wert", "Calculate the value", "Рассчитай значение");
        List<LocalizedText> hints = List.of(title, prompt, title);
        MissionActivities activities = new MissionActivities(
            new MissionActivities.MissionActivity(title, prompt, hints, null),
            new MissionActivities.MissionActivity(title, prompt, hints, "openConnection"),
            new MissionActivities.MissionCalculation(title, prompt, "I = U / R", "A", 4.5, 0.0001, Map.of("voltage", 9.0), hints)
        );
        return new CampaignLevel(level.id(), level.chapterId(), level.kind(), level.difficulty(), level.xpReward(), level.prerequisites(),
            level.title(), level.description(), level.instructions(), level.objectives(), level.hints(), level.requiredComponents(),
            level.availableComponents(), level.starter(), level.validationRules(), level.curriculumBand(), level.curriculumTopics(),
            level.curriculumReferences(), level.calculation(), level.optionalPractice(), activities);
    }
}