package com.asa.strom.game;

import com.asa.strom.game.domain.*;
import com.asa.strom.game.validation.CircuitSolver;
import com.asa.strom.game.validation.CircuitValidator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GameEngineTest {

    private static GameEngine engine;
    private static CampaignContent campaignFixture;

    @BeforeAll
    static void startEngine() throws IOException {
        engine = new GameEngine();
        campaignFixture = JsonMapper.builder().build().readValue(
            new ClassPathResource("fixtures/campaign.json").getInputStream(), CampaignContent.class);
    }


    @Test
    void sharedSolverAndCampaignRulesAcceptARealClosedCircuit() {
        EngineEvaluationResult result = evaluate(level(1), closedCircuit(), null, 0);

        assertTrue(result.complete(), result.toString());
        assertEquals(3, result.score().stars());
        assertEquals(30, result.score().xp());
        assertEquals(0.09, result.simulation().sourceCurrent(), 1e-9);
    }

    @Test
    void revisedCampaignPassesPublicationValidationAndRetainsOptionalPracticeMetadata() throws IOException {
        List<CatalogComponent> catalog = JsonMapper.builder().build().readValue(
            new ClassPathResource("game-engine/game/catalog.json").getInputStream(), new TypeReference<>() {});

        new CampaignContentValidator().validate(campaignWithActivities(), catalog);

        assertTrue(level(7).optionalPractice());
        assertFalse(Boolean.TRUE.equals(level(6).optionalPractice()));
        assertTrue(level(11).prerequisites().contains(6));
    }

    @Test
    void openCircuitDoesNotEarnProgressEvenWhenTheLevelDefinitionIsValid() {
        EngineEvaluationResult result = evaluate(level(1), openCircuit(), null, 0);

        assertFalse(result.complete());
        assertNull(result.score());
        assertTrue(result.failures().stream().anyMatch(failure -> "powered".equals(failure.code())));
    }

    @Test
    void javaSolverCalculatesSeriesAndParallelResistanceNetworks() throws IOException {
        List<CatalogComponent> catalog = JsonMapper.builder().build().readValue(
            new ClassPathResource("game-engine/game/catalog.json").getInputStream(), new TypeReference<>() {});
        CircuitSolver solver = new CircuitSolver();
        List<CircuitComponent> components = List.of(
            new CircuitComponent("source", "battery", 0.0, 0.0, 0, Map.of("voltage", 9)),
            new CircuitComponent("r1", "resistor", 0.0, 0.0, 0, Map.of("resistance", 100)),
            new CircuitComponent("r2", "resistor", 0.0, 0.0, 0, Map.of("resistance", 100))
        );
        Circuit series = new Circuit(components, List.of(
            new CircuitWire("series-1", "source:p", "r1:p"),
            new CircuitWire("series-2", "r1:n", "r2:p"),
            new CircuitWire("series-3", "r2:n", "source:n")
        ), null);
        Circuit parallel = new Circuit(components, List.of(
            new CircuitWire("parallel-1", "source:p", "r1:p"),
            new CircuitWire("parallel-2", "source:p", "r2:p"),
            new CircuitWire("parallel-3", "r1:n", "source:n"),
            new CircuitWire("parallel-4", "r2:n", "source:n")
        ), null);

        SimulationResult seriesResult = solver.solve(series, catalog);
        SimulationResult parallelResult = solver.solve(parallel, catalog);

        assertTrue(seriesResult.ok(), seriesResult.toString());
        assertEquals(0.045, seriesResult.sourceCurrent(), 1e-9);
        assertEquals(200, seriesResult.equivalentResistance(), 1e-7);
        assertTrue(parallelResult.ok(), parallelResult.toString());
        assertEquals(0.18, parallelResult.sourceCurrent(), 1e-9);
        assertEquals(50, parallelResult.equivalentResistance(), 1e-7);
    }

    @Test
    void calculationAnswerMustBeCorrectForCompletion() {
        CampaignLevel level = withActivities(level(1), activitySet(4.5));
        EngineEvaluationResult missing = engine.evaluateActivity(level, "calculate", null, null, null, 0, null);
        EngineEvaluationResult wrong = engine.evaluateActivity(level, "calculate", null, null, null, 0, 5.5);
        EngineEvaluationResult correct = engine.evaluateActivity(level, "calculate", null, null, null, 0, 4.5);

        assertFalse(missing.complete(), missing.toString());
        assertFalse(wrong.complete(), wrong.toString());
        assertTrue(missing.failures().stream().anyMatch(failure -> "calculationAnswer".equals(failure.code())));
        assertTrue(wrong.failures().stream().anyMatch(failure -> "calculationAnswer".equals(failure.code())));
        assertTrue(correct.complete(), correct.toString());
    }

    @Test
    void missionCompletionRequiresValidatedBuildRepairAndPublishedCalculation() {
        CampaignLevel level = withActivities(level(1), activitySet(4.5));
        Circuit solution = closedCircuit();
        Circuit challenge = new Circuit(solution.components(), solution.wires().subList(1, solution.wires().size()), null);

        EngineEvaluationResult connect = engine.evaluateActivity(level, "connect", solution, null, null, 0, null);
        EngineEvaluationResult repaired = engine.evaluateActivity(level, "repair", solution, challenge, solution, 0, null);
        EngineEvaluationResult wrongAnswer = engine.evaluateActivity(level, "calculate", null, null, null, 0, 5.5);
        EngineEvaluationResult complete = engine.evaluateActivities(level, List.of(
            new GameRequests.ActivityEvidence("connect", null, solution, null),
            new GameRequests.ActivityEvidence("repair", challenge, solution, null),
            new GameRequests.ActivityEvidence("calculate", null, null, 4.5)
        ), 0);
        EngineEvaluationResult completeWithHint = engine.evaluateActivities(level, List.of(
            new GameRequests.ActivityEvidence("connect", null, solution, null),
            new GameRequests.ActivityEvidence("repair", challenge, solution, null),
            new GameRequests.ActivityEvidence("calculate", null, null, 4.5)
        ), 1);
        EngineEvaluationResult missingActivity = engine.evaluateActivities(level, List.of(
            new GameRequests.ActivityEvidence("connect", null, solution, null),
            new GameRequests.ActivityEvidence("repair", challenge, solution, null)
        ), 0);
        EngineEvaluationResult fabricatedChallenge = engine.evaluateActivity(level, "repair", solution, solution, solution, 0, null);

        assertTrue(connect.complete(), connect.toString());
        assertTrue(repaired.complete(), repaired.toString());
        assertFalse(wrongAnswer.complete(), wrongAnswer.toString());
        assertTrue(complete.complete(), complete.toString());
        assertEquals(3, complete.score().stars());
        assertEquals(2, completeWithHint.score().stars());
        assertFalse(missingActivity.complete());
        assertFalse(fabricatedChallenge.complete());
        assertTrue(fabricatedChallenge.failures().stream().anyMatch(failure -> "repairChallengeChanged".equals(failure.code())));
    }

    @Test
    void repairMayRestoreOneChangedElectricalParameterWithoutChangingTheWiring() {
        Circuit solution = closedCircuit();
        CampaignLevel base = level(1);
        ValidationRule targetResistance = new ValidationRule("parameter", null, "load", null, null, null,
            100.0, 0.0, null, null, "resistance", null, null, null, null, null, null);
        CampaignLevel level = withActivities(withRules(base, List.of(targetResistance)), activitySet(4.5));
        List<CircuitComponent> changedComponents = solution.components().stream().map(component -> {
            if (!"load".equals(component.id())) return component;
            Map<String, Object> params = new java.util.HashMap<>(component.params());
            params.put("resistance", 200.0);
            return new CircuitComponent(component.id(), component.type(), component.x(), component.y(), component.rotation(), params);
        }).toList();
        Circuit challenge = new Circuit(changedComponents, solution.wires(), null);

        assertTrue(engine.evaluateActivity(level, "connect", solution, null, null, 0, null).complete());
        assertTrue(engine.evaluateActivity(level, "repair", solution, challenge, solution, 0, null).complete());
    }

    @Test
    void switchControlRuleRejectsBypassedSwitchAndAcceptsWorkingSeriesSwitch() {
        CampaignLevel level = level(3);
        List<CircuitComponent> components = level.starter().components().stream().map(component -> {
            Map<String, Object> parameters = new java.util.HashMap<>(component.params());
            if ("control".equals(component.id())) parameters.put("closed", true);
            return new CircuitComponent(component.id(), component.type(), component.x(), component.y(), component.rotation(), parameters);
        }).toList();
        List<CircuitWire> seriesWires = List.of(
            new CircuitWire("source-switch", "source:p", "control:p"),
            new CircuitWire("switch-load", "control:n", "load:p"),
            new CircuitWire("load-return", "load:n", "source:n")
        );
        EngineEvaluationResult working = evaluate(level, new Circuit(components, seriesWires, null), null, 0);
        assertTrue(working.complete(), working.toString());

        List<CircuitWire> bypassedWires = new java.util.ArrayList<>(seriesWires);
        bypassedWires.add(new CircuitWire("switch-bypass", "source:p", "load:p"));
        List<CircuitComponent> openSwitchComponents = components.stream().map(component -> {
            if (!"control".equals(component.id())) return component;
            Map<String, Object> parameters = new java.util.HashMap<>(component.params());
            parameters.put("closed", false);
            return new CircuitComponent(component.id(), component.type(), component.x(), component.y(), component.rotation(), parameters);
        }).toList();
        EngineEvaluationResult bypassed = evaluate(level, new Circuit(openSwitchComponents, bypassedWires, null), null, 0);
        assertFalse(bypassed.complete(), bypassed.toString());
        assertTrue(bypassed.failures().stream().anyMatch(failure -> "switchControl".equals(failure.code())));
    }

    @Test
    void malformedTerminalReferencesFailClosed() {
        Circuit circuit = new Circuit(openCircuit().components(),
            List.of(new CircuitWire("bad-wire", "source:unknown", "load:p")), null);
        EngineEvaluationResult result = evaluate(level(1), circuit, null, 0);

        assertTrue(result.invalid());
        assertFalse(result.complete());
    }

    @Test
    void routePointsRoundTripAndDoNotChangeCircuitSimulation() throws IOException {
        JsonMapper mapper = JsonMapper.builder().build();
        Circuit routed = new Circuit(closedCircuit().components(), List.of(
            new CircuitWire("wire-positive", "source:p", "load:p", List.of(new CircuitWire.RoutePoint(180.0, 40.0))),
            new CircuitWire("wire-return", "load:n", "source:n")
        ), null);
        Circuit restored = mapper.readValue(mapper.writeValueAsBytes(routed), Circuit.class);

        assertEquals(1, restored.wires().get(0).points().size());
        assertEquals(new CircuitWire.RoutePoint(180.0, 40.0), restored.wires().get(0).points().get(0));
        EngineEvaluationResult result = evaluate(level(1), restored, null, 0);
        assertTrue(result.complete(), result.toString());
        assertEquals(0.09, result.simulation().sourceCurrent(), 1e-9);

        CircuitValidator validator = new CircuitValidator();
        assertFalse(validator.isValid(new Circuit(routed.components(), List.of(new CircuitWire("wire-positive", "source:p", "load:p",
            java.util.Collections.nCopies(33, new CircuitWire.RoutePoint(0.0, 0.0)))), null), engine.catalog()));
        assertFalse(validator.isValid(new Circuit(routed.components(), List.of(new CircuitWire("wire-positive", "source:p", "load:p",
            List.of(new CircuitWire.RoutePoint(9001.0, 0.0)))), null), engine.catalog()));
    }

    @Test
    void campaignIsAvailableAsTestFixtureButNotBackendRuntimeContent() {
        assertTrue(new ClassPathResource("fixtures/campaign.json").exists());
        assertFalse(new ClassPathResource("game-engine/game/campaign.json").exists());
        assertTrue(new ClassPathResource("game-engine/game/catalog.json").exists());
        assertFalse(new ClassPathResource("game-engine/physics/solver.js").exists());
        assertFalse(new ClassPathResource("game-engine/game/circuit-validation.js").exists());
        assertFalse(new ClassPathResource("game-engine/game/home-model.js").exists());
        assertFalse(new ClassPathResource("game-engine/game/campaign.js").exists());
        assertFalse(new ClassPathResource("game-engine/game/catalog.js").exists());
        assertFalse(new ClassPathResource("game-engine/game/state.js").exists());
        assertFalse(new ClassPathResource("game-engine/game/home.js").exists());
    }

    @Test
    void importedCampaignPassesJavaValidationBeforePublication() {
        CampaignContentValidator validator = new CampaignContentValidator();
        assertDoesNotThrow(() -> validator.validate(campaignWithActivities(), engine.catalog()));
    }

    @Test
    void saveOnlyStillUsesStructuralValidationWithoutRunningCircuitCompletion() {
        EngineEvaluationResult accepted = engine.evaluate(new EngineEvaluationRequest(level(1), openCircuit(), null, 0, null, true));
        Circuit malformed = new Circuit(openCircuit().components(),
            List.of(new CircuitWire("bad-wire", "source:unknown", "load:p")), null);
        EngineEvaluationResult rejected = engine.evaluate(new EngineEvaluationRequest(level(1), malformed, null, 0, null, true));

        assertFalse(accepted.invalid());
        assertNull(accepted.complete());
        assertTrue(rejected.invalid());
        assertFalse(rejected.complete());
    }

    @Test
    void homeMissionValidationStillRunsThroughThePureHomeModel() {
        Map<String, HomeRoomEnvironment> rooms = Map.of(
            "living", roomEnvironment(), "kitchen", roomEnvironment(), "bedroom", roomEnvironment(),
            "bathroom", roomEnvironment(), "hallway", roomEnvironment(), "garage", roomEnvironment(), "garden", roomEnvironment()
        );
        HomeDesign home = new HomeDesign(2, List.of(new HomeDevice("living-light", "living", "light", null, true)),
            List.of(), List.of(), new HomeEnvironment(rooms, true, 0.7, null, null, null, null, null), 21.0);
        EngineEvaluationResult result = engine.evaluate(new EngineEvaluationRequest(level(91), openCircuit(), home, 0, null, false));

        assertTrue(result.complete(), result.toString());
        assertNotNull(result.score());
        assertTrue(result.score().stars() >= 1);
    }

    @Test
    void disconnectedSensorControllerPathCannotCompleteHomeAutomationMission() {
        HomeDesign home = new HomeDesign(2, List.of(
            new HomeDevice("motion-sensor", "living", "sensor", "motion", null),
            new HomeDevice("controller", "living", "controller", null, null),
            new HomeDevice("living-light", "living", "light", null, null)
        ), List.of(), List.of(new HomeRule("motion-rule", "living", "motion", "light", false,
            "motion-sensor", null, "controller", "living-light", null)),
            new HomeEnvironment(Map.of("living", roomEnvironment()), true, 0.7, null, null, null, null, null), 21.0);

        EngineEvaluationResult result = engine.evaluate(new EngineEvaluationRequest(level(93), openCircuit(), home, 0, null, false));

        assertFalse(result.complete());
        assertTrue(result.failures().stream().anyMatch(failure -> "homeDisconnectedRule".equals(failure.code())));
    }

    private static HomeRoomEnvironment roomEnvironment() {
        return new HomeRoomEnvironment(false, false, 18.0, false, false);
    }

    private static EngineEvaluationResult evaluate(CampaignLevel level, Circuit circuit, Double answer, int hints) {
        return engine.evaluate(new EngineEvaluationRequest(level, circuit, null, hints, answer, false));
    }

    private static CampaignLevel level(int id) {
        return campaignFixture.levels().stream().filter(item -> item.id() == id).findFirst().orElseThrow();
    }

    private static CampaignContent campaignWithActivities() {
        return new CampaignContent(campaignFixture.schemaVersion(), campaignFixture.chapters(),
            campaignFixture.levels().stream().map(level -> withActivities(level, activitySet(1.0))).toList(),
            campaignFixture.curriculumReferences());
    }

    private static CampaignLevel withActivities(CampaignLevel level, MissionActivities activities) {
        return new CampaignLevel(level.id(), level.chapterId(), level.kind(), level.difficulty(), level.xpReward(),
            level.prerequisites(), level.title(), level.description(), level.instructions(), level.objectives(), level.hints(),
            level.requiredComponents(), level.availableComponents(), level.starter(), level.validationRules(), level.curriculumBand(),
            level.curriculumTopics(), level.curriculumReferences(), level.calculation(), level.optionalPractice(), activities);
    }

    private static CampaignLevel withRules(CampaignLevel level, List<ValidationRule> rules) {
        return new CampaignLevel(level.id(), level.chapterId(), level.kind(), level.difficulty(), level.xpReward(),
            level.prerequisites(), level.title(), level.description(), level.instructions(), level.objectives(), level.hints(),
            level.requiredComponents(), level.availableComponents(), level.starter(), rules, level.curriculumBand(),
            level.curriculumTopics(), level.curriculumReferences(), level.calculation(), level.optionalPractice(), level.activities());
    }

    private static MissionActivities activitySet(double answer) {
        LocalizedText title = new LocalizedText("Aktivität", "Activity", "Задание");
        LocalizedText prompt = new LocalizedText("Berechne den Wert", "Calculate the value", "Рассчитай значение");
        List<LocalizedText> hints = List.of(title, prompt, title);
        return new MissionActivities(
            new MissionActivities.MissionActivity(title, prompt, hints, null),
            new MissionActivities.MissionActivity(title, prompt, hints, "openConnection"),
            new MissionActivities.MissionCalculation(title, prompt, "I = U / R", "A", answer, 0.0001, Map.of("voltage", 9.0), hints)
        );
    }

    private static Circuit closedCircuit() {
        return new Circuit(openCircuit().components(), List.of(
            new CircuitWire("wire-positive", "source:p", "load:p"),
            new CircuitWire("wire-return", "load:n", "source:n")
        ), null);
    }

    private static Circuit completedStarter(CampaignLevel level) {
        return new Circuit(level.starter().components(), List.of(
            new CircuitWire("positive", "source:p", "load:p"),
            new CircuitWire("return", "load:n", "source:n")
        ), null);
    }

    private static Circuit openCircuit() {
        return new Circuit(List.of(
            new CircuitComponent("source", "battery", 100.0, 100.0, 0, Map.of("voltage", 9)),
            new CircuitComponent("load", "bulb", 300.0, 100.0, 0, Map.of("resistance", 100))
        ), List.of(), null);
    }
}