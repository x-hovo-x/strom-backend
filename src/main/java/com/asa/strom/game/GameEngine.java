package com.asa.strom.game;

import com.asa.strom.game.GameRequests.ActivityEvidence;
import com.asa.strom.game.domain.*;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GameEngine {

    private final JsonMapper objectMapper;
    private final List<CatalogComponent> catalog;
    private final LevelValidator validator;

    public GameEngine() throws IOException {
        objectMapper = JsonMapper.builder().build();
        catalog = objectMapper.readValue(resource("game/catalog.json"), new TypeReference<>() {});
        validator = new LevelValidator(new CircuitValidator(), new CircuitSolver(), new HomeValidator());
    }


    public List<CatalogComponent> catalog() {
        return catalog;
    }

    public EngineEvaluationResult evaluate(EngineEvaluationRequest input) {
        return validator.evaluate(input.level(), input.circuit(), input.home(), input.hintsUsed(), input.calculationAnswer(),
            Boolean.TRUE.equals(input.saveOnly()), catalog);
    }

    public EngineEvaluationResult evaluateActivity(CampaignLevel level, String type, Circuit circuit, Circuit challenge,
                                                    Circuit baseline, Integer hintsUsed, Double answer) {
        if (level.activities() == null || !level.activities().completeSet()) {
            return new EngineEvaluationResult(false, false, List.of(new EngineFailure("activitiesUnavailable", Map.of())), null, null);
        }
        if ("calculate".equals(type)) {
            MissionActivities.MissionCalculation calculation = level.activities().calculate();
            boolean correct = answer != null && calculation.answer() != null && calculation.tolerance() != null
                && Double.isFinite(answer) && Double.isFinite(calculation.answer()) && Double.isFinite(calculation.tolerance())
                && calculation.tolerance() >= 0 && Math.abs(answer - calculation.answer()) <= calculation.tolerance();
            return new EngineEvaluationResult(false, correct, correct ? List.of()
                : List.of(new EngineFailure("calculationAnswer", Map.of())), null, null);
        }
        CampaignLevel activityLevel = level.withoutCalculation();
        if ("connect".equals(type)) {
            return evaluate(new EngineEvaluationRequest(activityLevel, circuit, circuit == null ? null : circuit.home(), hintsUsed, null, false));
        }
        if (!"repair".equals(type) || challenge == null) {
            return new EngineEvaluationResult(false, false, List.of(new EngineFailure("repairChallengeRequired", Map.of())), null, null);
        }
        if (baseline == null) {
            return new EngineEvaluationResult(false, false, List.of(new EngineFailure("repairBaselineRequired", Map.of())), null, null);
        }
        EngineEvaluationResult baselineResult = evaluate(new EngineEvaluationRequest(activityLevel, baseline,
            baseline.home(), 0, null, false));
        if (!Boolean.TRUE.equals(baselineResult.complete())) {
            return new EngineEvaluationResult(Boolean.TRUE.equals(baselineResult.invalid()), false,
                List.of(new EngineFailure("repairBaselineIncomplete", Map.of())), null, baselineResult.simulation());
        }
        if (!isMissionBreakingChange(level, baseline, challenge)) {
            return new EngineEvaluationResult(false, false, List.of(new EngineFailure("repairChallengeChanged", Map.of())), null, null);
        }
        EngineEvaluationResult challengeResult = evaluate(new EngineEvaluationRequest(activityLevel, challenge,
            challenge.home(), 0, null, false));
        if (Boolean.TRUE.equals(challengeResult.invalid())) return challengeResult;
        if (Boolean.TRUE.equals(challengeResult.complete())) {
            return new EngineEvaluationResult(false, false, List.of(new EngineFailure("repairFaultMissing", Map.of())), null,
                challengeResult.simulation());
        }
        return evaluate(new EngineEvaluationRequest(activityLevel, circuit, circuit == null ? null : circuit.home(), hintsUsed, null, false));
    }

    public EngineEvaluationResult evaluateActivities(CampaignLevel level, List<ActivityEvidence> activities,
                                                      Integer hintsUsed) {
        if (activities == null || activities.size() != 3 || level.activities() == null || !level.activities().completeSet()) {
            return new EngineEvaluationResult(false, false, List.of(new EngineFailure("activitiesRequired", Map.of())), null, null);
        }
        Map<String, ActivityEvidence> evidence = new java.util.HashMap<>();
        for (ActivityEvidence activity : activities) {
            if (activity == null || activity.type() == null || evidence.putIfAbsent(activity.type(), activity) != null) {
                return new EngineEvaluationResult(false, false, List.of(new EngineFailure("activitiesInvalid", Map.of())), null, null);
            }
        }
        if (!evidence.keySet().equals(Set.of("connect", "repair", "calculate"))
            || evidence.get("connect").solution() == null || evidence.get("repair").challenge() == null
            || evidence.get("repair").solution() == null || evidence.get("calculate").answer() == null) {
            return new EngineEvaluationResult(false, false, List.of(new EngineFailure("activitiesRequired", Map.of())), null, null);
        }
        List<EngineFailure> failures = new ArrayList<>();
        Circuit connectCircuit = evidence.get("connect").solution();
        EngineEvaluationResult connect = evaluateActivity(level, "connect", connectCircuit, null, null, hintsUsed, null);
        addActivityFailures(failures, "connect", connect);
        ActivityEvidence repairEvidence = evidence.get("repair");
        EngineEvaluationResult repair = evaluateActivity(level, "repair", repairEvidence.solution(), repairEvidence.challenge(),
            connectCircuit, hintsUsed, null);
        addActivityFailures(failures, "repair", repair);
        EngineEvaluationResult calculation = evaluateActivity(level, "calculate", null, null, null, hintsUsed, evidence.get("calculate").answer());
        addActivityFailures(failures, "calculate", calculation);
        if (!failures.isEmpty()) return new EngineEvaluationResult(false, false, List.copyOf(failures), null,
            repair.simulation() != null ? repair.simulation() : connect.simulation());
        return evaluate(new EngineEvaluationRequest(level.withoutCalculation(), repairEvidence.solution(),
            repairEvidence.solution().home(), hintsUsed, null, false));
    }

    private static boolean isMissionBreakingChange(CampaignLevel level, Circuit baseline, Circuit challenge) {
        if (baseline == null || challenge == null) return false;
        if ("home".equals(level.kind())) return isHomeRepair(baseline.home(), challenge.home());
        if (baseline.components() == null || challenge.components() == null || baseline.wires() == null || challenge.wires() == null) return false;
        if (baseline.components().equals(challenge.components())) {
            if (isSingleWireRemoval(baseline.wires(), challenge.wires())) return true;
            return (isSingleSwitchToggle(baseline.components(), challenge.components())
                || isSingleComponentParameterChange(baseline.components(), challenge.components()))
                && baseline.wires().equals(challenge.wires());
        }
        if (isSingleComponentParameterChange(baseline.components(), challenge.components())
            && baseline.wires().equals(challenge.wires())) return true;
        if (baseline.components().size() != challenge.components().size() + 1) return false;
        for (CircuitComponent removed : baseline.components()) {
            List<CircuitComponent> remaining = baseline.components().stream().filter(component -> !component.id().equals(removed.id())).toList();
            if (!remaining.equals(challenge.components())) continue;
            List<CircuitWire> remainingWires = baseline.wires().stream()
                .filter(wire -> !wire.from().startsWith(removed.id() + ":") && !wire.to().startsWith(removed.id() + ":"))
                .toList();
            if (remainingWires.equals(challenge.wires())) return true;
        }
        return false;
    }

    private static boolean isSingleWireRemoval(List<CircuitWire> baseline, List<CircuitWire> challenge) {
        if (baseline.size() != challenge.size() + 1) return false;
        List<CircuitWire> remaining = new ArrayList<>(baseline);
        return challenge.stream().allMatch(remaining::remove) && remaining.size() == 1;
    }

    private static boolean isSingleSwitchToggle(List<CircuitComponent> baseline, List<CircuitComponent> challenge) {
        int changed = 0;
        for (int index = 0; index < baseline.size(); index++) {
            CircuitComponent before = baseline.get(index);
            CircuitComponent after = challenge.get(index);
            if (before.equals(after)) continue;
            if (!"switch".equals(before.type()) || !before.id().equals(after.id()) || !before.type().equals(after.type())
                || !java.util.Objects.equals(before.x(), after.x()) || !java.util.Objects.equals(before.y(), after.y())
                || !java.util.Objects.equals(before.rotation(), after.rotation())) return false;
            Map<String, Object> beforeParams = new java.util.HashMap<>(before.params() == null ? Map.of() : before.params());
            Map<String, Object> afterParams = new java.util.HashMap<>(after.params() == null ? Map.of() : after.params());
            Object beforeClosed = beforeParams.remove("closed");
            Object afterClosed = afterParams.remove("closed");
            if (!(beforeClosed instanceof Boolean) || !(afterClosed instanceof Boolean)
                || beforeClosed.equals(afterClosed) || !beforeParams.equals(afterParams)) return false;
            changed++;
        }
        return changed == 1;
    }

    private static boolean isSingleComponentParameterChange(List<CircuitComponent> baseline, List<CircuitComponent> challenge) {
        if (baseline.size() != challenge.size()) return false;
        int changedComponents = 0;
        for (int index = 0; index < baseline.size(); index++) {
            CircuitComponent before = baseline.get(index);
            CircuitComponent after = challenge.get(index);
            if (before.equals(after)) continue;
            if (!before.id().equals(after.id()) || !before.type().equals(after.type())
                || !java.util.Objects.equals(before.x(), after.x()) || !java.util.Objects.equals(before.y(), after.y())
                || !java.util.Objects.equals(before.rotation(), after.rotation())) return false;
            Map<String, Object> beforeParams = new java.util.HashMap<>(before.params() == null ? Map.of() : before.params());
            Map<String, Object> afterParams = new java.util.HashMap<>(after.params() == null ? Map.of() : after.params());
            if (!beforeParams.keySet().equals(afterParams.keySet())) return false;
            int changedParameters = 0;
            for (String key : beforeParams.keySet()) {
                Object left = beforeParams.get(key);
                Object right = afterParams.get(key);
                if (java.util.Objects.equals(left, right)) continue;
                if (!(left instanceof Number) || !(right instanceof Number)
                    || Double.compare(((Number) left).doubleValue(), ((Number) right).doubleValue()) == 0) return false;
                changedParameters++;
            }
            if (changedParameters != 1 || ++changedComponents != 1) return false;
        }
        return changedComponents == 1;
    }

    private static boolean isHomeRepair(HomeDesign baseline, HomeDesign challenge) {
        if (baseline == null || challenge == null || !java.util.Objects.equals(baseline.version(), challenge.version())
            || !java.util.Objects.equals(baseline.environment(), challenge.environment())
            || !java.util.Objects.equals(baseline.targetTemperature(), challenge.targetTemperature())) return false;
        List<HomeDevice> devices = baseline.devices() == null ? List.of() : baseline.devices();
        List<HomeDevice> changedDevices = challenge.devices() == null ? List.of() : challenge.devices();
        List<HomeConnection> links = baseline.connections() == null ? List.of() : baseline.connections();
        List<HomeConnection> changedLinks = challenge.connections() == null ? List.of() : challenge.connections();
        List<HomeRule> rules = baseline.rules() == null ? List.of() : baseline.rules();
        List<HomeRule> changedRules = challenge.rules() == null ? List.of() : challenge.rules();
        if (devices.equals(changedDevices) && rules.equals(changedRules) && isSingleHomeLinkRemoval(links, changedLinks)) return true;
        for (HomeRule removed : rules) {
            List<HomeRule> remainingRules = rules.stream().filter(rule -> !rule.id().equals(removed.id())).toList();
            if (!remainingRules.equals(changedRules) || !devices.equals(changedDevices)) continue;
            List<String> linkedIds = java.util.Arrays.asList(removed.sensorId(), removed.darkSensorId(), removed.controllerId(), removed.actuatorId());
            List<HomeConnection> remainingLinks = links.stream().filter(link -> !(linkedIds.contains(link.from()) && linkedIds.contains(link.to()))).toList();
            if (remainingLinks.equals(changedLinks)) return true;
        }
        for (HomeDevice removed : devices) {
            List<HomeDevice> remainingDevices = devices.stream().filter(device -> !device.id().equals(removed.id())).toList();
            if (!remainingDevices.equals(changedDevices)) continue;
            List<HomeConnection> remainingLinks = links.stream().filter(link -> !removed.id().equals(link.from()) && !removed.id().equals(link.to())).toList();
            List<HomeRule> remainingRules = rules.stream().filter(rule -> !java.util.Arrays.asList(rule.sensorId(), rule.darkSensorId(),
                rule.controllerId(), rule.actuatorId()).contains(removed.id())).toList();
            if (remainingLinks.equals(changedLinks) && remainingRules.equals(changedRules)) return true;
        }
        if (links.equals(changedLinks) && rules.equals(changedRules) && devices.size() == changedDevices.size()) {
            int changedDeviceCount = 0;
            for (int index = 0; index < devices.size(); index++) {
                HomeDevice before = devices.get(index);
                HomeDevice after = changedDevices.get(index);
                if (before.equals(after)) continue;
                if (!before.id().equals(after.id()) || !java.util.Objects.equals(before.room(), after.room())
                    || !java.util.Objects.equals(before.type(), after.type()) || !java.util.Objects.equals(before.sensor(), after.sensor())
                    || Boolean.FALSE.equals(before.enabled()) || !Boolean.FALSE.equals(after.enabled()) || ++changedDeviceCount != 1) return false;
            }
            return changedDeviceCount == 1;
        }
        return false;
    }

    private static boolean isSingleHomeLinkRemoval(List<HomeConnection> baseline, List<HomeConnection> challenge) {
        if (baseline.size() != challenge.size() + 1) return false;
        List<HomeConnection> remaining = new ArrayList<>(baseline);
        return challenge.stream().allMatch(remaining::remove) && remaining.size() == 1;
    }

    private static void addActivityFailures(List<EngineFailure> failures, String type, EngineEvaluationResult result) {
        if (Boolean.TRUE.equals(result.complete())) return;
        if (result.failures() == null || result.failures().isEmpty()) {
            failures.add(new EngineFailure("activityIncomplete", Map.of("activity", type)));
            return;
        }
        for (EngineFailure failure : result.failures()) {
            failures.add(new EngineFailure(failure.code(), Map.of("activity", type)));
        }
    }

    private static String resource(String path) throws IOException {
        return new ClassPathResource("game-engine/" + path).getContentAsString(StandardCharsets.UTF_8);
    }
}