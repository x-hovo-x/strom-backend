package com.asa.strom.game;

import com.asa.strom.game.domain.CampaignContent;
import com.asa.strom.game.domain.CatalogComponent;
import com.asa.strom.game.domain.EngineEvaluationRequest;
import com.asa.strom.game.domain.EngineEvaluationResult;
import com.asa.strom.game.validation.CircuitSolver;
import com.asa.strom.game.validation.CircuitValidator;
import com.asa.strom.game.validation.HomeValidator;
import com.asa.strom.game.validation.LevelValidator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Component
public class GameEngine {

    private final JsonMapper objectMapper;
    private final CampaignContent campaign;
    private final CampaignContent previousCampaign;
    private final PreviousHints previousHints;
    private final CampaignContent previousContentReview;
    private final List<CatalogComponent> catalog;
    private final LevelValidator validator;

    public GameEngine() throws IOException {
        objectMapper = JsonMapper.builder().build();
        previousCampaign = objectMapper.readValue(resource("game/campaign.v1.json"), CampaignContent.class);
        previousHints = objectMapper.readValue(resource("game/learning-hints.json"), PreviousHints.class);
        previousContentReview = objectMapper.readValue(resource("game/content-review.json"), CampaignContent.class);
        campaign = objectMapper.readValue(resource("game/campaign.json"), CampaignContent.class);
        catalog = objectMapper.readValue(resource("game/catalog.json"), new TypeReference<>() {});
        validator = new LevelValidator(new CircuitValidator(), new CircuitSolver(), new HomeValidator());
    }

    public CampaignContent campaign() {
        return campaign;
    }

    public CampaignContent previousCampaign() {
        return previousCampaign;
    }

    public PreviousHints previousHints() {
        return previousHints;
    }

    public CampaignContent previousContentReview() {
        return previousContentReview;
    }

    public List<CatalogComponent> catalog() {
        return catalog;
    }

    public EngineEvaluationResult evaluate(EngineEvaluationRequest input) {
        return validator.evaluate(input.level(), input.circuit(), input.home(), input.hintsUsed(), input.calculationAnswer(),
            Boolean.TRUE.equals(input.saveOnly()), catalog);
    }

    private static String resource(String path) throws IOException {
        return new ClassPathResource("game-engine/" + path).getContentAsString(StandardCharsets.UTF_8);
    }

    public record PreviousHints(Integer schemaVersion,
                                java.util.Map<String, List<com.asa.strom.game.domain.LocalizedText>> previousHints,
                                java.util.Map<String, List<com.asa.strom.game.domain.LocalizedText>> authoredHints) {
    }

}