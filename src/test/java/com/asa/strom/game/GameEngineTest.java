package com.asa.strom.game;

import com.asa.strom.game.domain.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GameEngineTest {

    private static GameEngine engine;

    @BeforeAll
    static void startEngine() throws IOException {
        engine = new GameEngine();
    }

    @AfterAll
    static void stopEngine() {
        engine.close();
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
    void openCircuitDoesNotEarnProgressEvenWhenTheLevelDefinitionIsValid() {
        EngineEvaluationResult result = evaluate(level(1), openCircuit(), null, 0);

        assertFalse(result.complete());
        assertNull(result.score());
        assertTrue(result.failures().stream().anyMatch(failure -> "powered".equals(failure.code())));
    }

    @Test
    void calculationAnswerIsCheckedByTheSharedEngine() {
        CampaignLevel level = level(23);
        double correctAnswer = level.calculation().answer();
        EngineEvaluationResult wrong = evaluate(level, level.starter(), correctAnswer + 1, 0);
        EngineEvaluationResult correct = evaluate(level, level.starter(), correctAnswer, 0);

        assertTrue(wrong.failures().stream().anyMatch(failure -> "calculationAnswer".equals(failure.code())));
        assertFalse(correct.failures().stream().anyMatch(failure -> "calculationAnswer".equals(failure.code())));
    }

    @Test
    void malformedTerminalReferencesFailClosed() {
        Circuit circuit = new Circuit(openCircuit().components(),
            List.of(new CircuitWire("bad-wire", "source:unknown", "load:p")), null);
        EngineEvaluationResult result = evaluate(level(1), circuit, null, 0);

        assertTrue(result.invalid());
        assertFalse(result.complete());
    }

    private static EngineEvaluationResult evaluate(CampaignLevel level, Circuit circuit, Double answer, int hints) {
        return engine.evaluate(new EngineEvaluationRequest(level, circuit, null, hints, answer, false));
    }

    private static CampaignLevel level(int id) {
        return engine.campaign().levels().stream().filter(item -> item.id() == id).findFirst().orElseThrow();
    }

    private static Circuit closedCircuit() {
        return new Circuit(openCircuit().components(), List.of(
            new CircuitWire("wire-positive", "source:p", "load:p"),
            new CircuitWire("wire-return", "load:n", "source:n")
        ), null);
    }

    private static Circuit openCircuit() {
        return new Circuit(List.of(
            new CircuitComponent("source", "battery", 100.0, 100.0, 0, Map.of("voltage", 9)),
            new CircuitComponent("load", "bulb", 300.0, 100.0, 0, Map.of("resistance", 100))
        ), List.of(), null);
    }
}