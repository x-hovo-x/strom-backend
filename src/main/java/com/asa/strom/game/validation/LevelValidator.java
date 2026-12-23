package com.asa.strom.game.validation;

import com.asa.strom.game.domain.*;

import java.util.*;

public final class LevelValidator {
    private final CircuitValidator circuitValidator;
    private final CircuitSolver solver;
    private final HomeValidator homeValidator;

    public LevelValidator(CircuitValidator circuitValidator, CircuitSolver solver, HomeValidator homeValidator) {
        this.circuitValidator = circuitValidator;
        this.solver = solver;
        this.homeValidator = homeValidator;
    }

    public EngineEvaluationResult evaluate(CampaignLevel level, Circuit circuit, com.asa.strom.game.domain.HomeDesign home,
                                           Integer hintsUsed, Double calculationAnswer, boolean saveOnly,
                                           List<CatalogComponent> catalog) {
        List<EngineFailure> failures = new ArrayList<>();
        if (!circuitValidator.isValid(circuit, catalog)) {
            failures.add(failure("invalidCircuit", Map.of()));
            return new EngineEvaluationResult(true, false, failures, null, null);
        }
        if (saveOnly) return new EngineEvaluationResult(false, null, List.of(), null, null);
        if (level == null || level.validationRules() == null || level.validationRules().isEmpty()) {
            return new EngineEvaluationResult(false, false, List.of(failure("invalidLevel", Map.of())), null, null);
        }
        SimulationResult simulation = solver.solve(circuit, catalog);
        boolean expectedProtectionTrip = isExpectedProtectionTrip(level, circuit, simulation);
        if (!Boolean.TRUE.equals(simulation.ok()) && !expectedProtectionTrip) {
            failures.add(failure("solverFault", Map.of()));
            return new EngineEvaluationResult(false, false, failures, null, simulation);
        }
        if (!"home".equals(level.kind()) && level.availableComponents() != null
            && circuit.components().stream().anyMatch(component -> !level.availableComponents().contains(component.type()))) {
            failures.add(failure("componentUnavailable", Map.of()));
        }
        if (!"home".equals(level.kind()) && level.requiredComponents() != null) {
            for (Map.Entry<String, Integer> required : level.requiredComponents().entrySet()) {
                long count = circuit.components().stream().filter(component -> required.getKey().equals(component.type())).count();
                if (count < required.getValue()) failures.add(failure("componentCount", Map.of("type", required.getKey(), "count", required.getValue())));
            }
        }
        if ("home".equals(level.kind())) {
            com.asa.strom.game.domain.HomeDesign effectiveHome = home != null ? home : circuit.home();
            failures.addAll(homeValidator.validate(level, effectiveHome));
        } else {
            failures.addAll(validateRules(level, circuit, simulation, catalog));
        }
        boolean calculationCorrect = level.calculation() == null || (calculationAnswer != null && level.calculation().answer() != null
            && level.calculation().tolerance() != null && close(calculationAnswer, level.calculation().answer(), level.calculation().tolerance()));
        if (!calculationCorrect) failures.add(failure("calculationAnswer", Map.of()));
        boolean complete = failures.isEmpty();
        EngineScore score = complete
            ? score(level, circuit, home != null ? home : circuit.home(), hintsUsed == null ? 0 : hintsUsed, calculationCorrect) : null;
        return new EngineEvaluationResult(false, complete, List.copyOf(failures), score, simulation);
    }

    private List<EngineFailure> validateRules(CampaignLevel level, Circuit circuit, SimulationResult result, List<CatalogComponent> catalog) {
        List<EngineFailure> failures = new ArrayList<>();
        Topology topology = topology(circuit, catalog);
        if (topology == null) return List.of(failure("invalidCircuit", Map.of()));
        for (ValidationRule rule : level.validationRules()) {
            if (rule == null || rule.kind() == null) {
                failures.add(failure("unknownRule", Map.of()));
                continue;
            }
            boolean passed;
            CircuitComponent component = findComponent(circuit, rule.componentId());
            SimulationResult.ComponentMeasurement reading = component == null || result.components() == null ? null : result.components().get(component.id());
            switch (rule.kind()) {
                case "powered" -> {
                    int count = 0;
                    for (CircuitComponent item : circuit.components()) {
                        if ((rule.type() == null || rule.type().equals(item.type())) && (rule.componentId() == null || rule.componentId().equals(item.id()))) {
                            SimulationResult.ComponentMeasurement measurement = result.components().get(item.id());
                            double current = measurement == null || measurement.current() == null ? Double.NaN : Math.abs(measurement.current());
                            if (Double.isFinite(current) && current > (rule.minCurrent() == null ? 0.000001 : rule.minCurrent())
                                && (rule.maxCurrent() == null || current <= rule.maxCurrent())) count++;
                        }
                    }
                    passed = count >= (rule.count() == null ? 1 : rule.count());
                }
                case "componentCount" -> passed = circuit.components().stream().filter(item -> rule.type().equals(item.type())).count() >= (rule.count() == null ? 0 : rule.count());
                case "sourceCurrent" -> passed = close(result.sourceCurrent(), number(rule.value()), rule.tolerance());
                case "equivalentResistance" -> passed = close(result.equivalentResistance(), number(rule.value()), rule.tolerance());
                case "branchCurrent" -> passed = close(reading == null || reading.current() == null ? null : Math.abs(reading.current()), number(rule.value()), rule.tolerance());
                case "voltage" -> passed = close(reading == null || reading.voltage() == null ? null : Math.abs(reading.voltage()), number(rule.value()), rule.tolerance());
                case "series" -> passed = connectedInSeries(topology, rule.componentIds());
                case "parallel" -> passed = connectedInParallel(topology, rule.componentIds());
                case "parameter" -> {
                    Object actual = component == null || component.params() == null ? null : component.params().get(rule.param());
                    passed = rule.value() instanceof Number expected ? close(asDouble(actual), expected.doubleValue(), rule.tolerance()) : java.util.Objects.equals(actual, rule.value());
                }
                case "power" -> {
                    Double actual = rule.componentId() == null ? result.totalPower() : reading == null ? null : reading.power();
                    passed = close(actual, number(rule.value()), rule.tolerance());
                }
                case "meterPlacement" -> passed = meterPlacement(rule, circuit, topology);
                case "meterInRange" -> passed = "multimeter".equals(component == null ? null : component.type())
                    && reading != null && Boolean.FALSE.equals(reading.overrange());
                case "protectionTrip" -> passed = isExpectedProtectionTrip(level, circuit, result)
                    && result.fault() != null && rule.componentId().equals(result.fault().componentId());
                case "protectionState" -> passed = component != null && Set.of("fuse", "breaker").contains(component.type())
                    && reading != null && java.util.Objects.equals(reading.tripped(), rule.tripped());
                case "warningPresent" -> passed = result.warnings() != null && result.warnings().stream().anyMatch(warning -> rule.code().equals(warning.code())
                    && (rule.componentId() == null || rule.componentId().equals(warning.componentId())));
                case "terminalConnection" -> passed = topology.nodeFor.containsKey(rule.from()) && topology.nodeFor.containsKey(rule.to())
                    && topology.nodeFor.get(rule.from()).equals(topology.nodeFor.get(rule.to()));
                case "switchControl" -> passed = switchControlsTarget(rule, circuit, catalog);
                case "homeMission" -> passed = false;
                default -> {
                    failures.add(failure("unknownRule", Map.of("kind", rule.kind())));
                    continue;
                }
            }
            if (!passed) failures.add(failure(rule.kind(), ruleParameters(rule)));
        }
        return failures;
    }

    private EngineScore score(CampaignLevel level, Circuit circuit, com.asa.strom.game.domain.HomeDesign home, int hintsUsed, boolean calculationCorrect) {
        EngineScore.EfficiencyAssessment assessment;
        boolean efficient;
        if ("home".equals(level.kind())) {
            assessment = homeValidator.assessEfficiency(level, home);
            efficient = Boolean.TRUE.equals(assessment.efficient());
        } else {
            int required = level.requiredComponents() == null ? 0 : level.requiredComponents().values().stream().mapToInt(Integer::intValue).sum();
            int threshold = Math.max(required, level.starter() == null || level.starter().components() == null ? 0 : level.starter().components().size());
            int extras = Math.max(0, circuit.components().size() - threshold);
            efficient = extras == 0;
            assessment = new EngineScore.EfficiencyAssessment(efficient, extras, List.of(), List.of(), List.of(), false);
        }
        boolean hasCalculation = level.calculation() != null || level.activities() != null && level.activities().calculate() != null;
        boolean independent = hintsUsed == 0 && (!hasCalculation || calculationCorrect);
        int stars = 1 + (efficient ? 1 : 0) + (efficient && independent ? 1 : 0);
        int xpReward = level.xpReward() == null ? 0 : level.xpReward();
        return new EngineScore(stars, (int) Math.round((double) xpReward * stars / 3), efficient, assessment);
    }

    private static boolean isExpectedProtectionTrip(CampaignLevel level, Circuit circuit, SimulationResult result) {
        if (level == null || circuit == null || result == null || result.fault() == null || result.components() == null
            || !"overloaded".equals(result.fault().code())) return false;
        for (ValidationRule rule : level.validationRules()) {
            if (rule != null && "protectionTrip".equals(rule.kind()) && rule.componentId() != null
                && rule.componentId().equals(result.fault().componentId())) {
                SimulationResult.ComponentMeasurement reading = result.components().get(rule.componentId());
                return reading != null && Boolean.TRUE.equals(reading.tripped())
                    && circuit.components().stream().anyMatch(component -> rule.componentId().equals(component.id())
                        && Set.of("breaker", "fuse").contains(component.type()));
            }
        }
        return false;
    }

    private static boolean meterPlacement(ValidationRule rule, Circuit circuit, Topology topology) {
        CircuitComponent meter = findComponent(circuit, rule.componentId());
        CircuitComponent target = findComponent(circuit, rule.targetComponentId());
        if (meter == null || target == null) return false;
        String mode = "ammeter".equals(meter.type()) ? "current" : "voltmeter".equals(meter.type()) ? "voltage"
            : "multimeter".equals(meter.type()) ? String.valueOf(meter.params() == null ? "voltage" : meter.params().getOrDefault("mode", "voltage")) : null;
        if (!java.util.Objects.equals(mode, rule.mode())) return false;
        if ("current".equals(rule.mode())) return connectedInSeries(topology, List.of(meter.id(), target.id()));
        if (!"voltage".equals(rule.mode())) return false;
        List<String> meterPins = topology.componentPins.get(meter.id());
        List<String> targetPins = topology.componentPins.get(target.id());
        if (meterPins == null || targetPins == null || meterPins.size() != 2 || targetPins.size() != 2) return false;
        String a = topology.nodeFor.get(meterPins.get(0));
        String b = topology.nodeFor.get(meterPins.get(1));
        String c = topology.nodeFor.get(targetPins.get(0));
        String d = topology.nodeFor.get(targetPins.get(1));
        return !a.equals(b) && ((a.equals(c) && b.equals(d)) || (a.equals(d) && b.equals(c)));
    }

    private boolean switchControlsTarget(ValidationRule rule, Circuit circuit, List<CatalogComponent> catalog) {
        CircuitComponent control = findComponent(circuit, rule.componentId());
        CircuitComponent target = findComponent(circuit, rule.targetComponentId());
        if (control == null || target == null || !"switch".equals(control.type()) || control.id().equals(target.id())) return false;
        SimulationResult closedResult = solver.solve(withSwitchState(circuit, control.id(), true), catalog);
        SimulationResult openResult = solver.solve(withSwitchState(circuit, control.id(), false), catalog);
        if (!Boolean.TRUE.equals(closedResult.ok()) || !Boolean.TRUE.equals(openResult.ok())) return false;
        SimulationResult.ComponentMeasurement closedReading = closedResult.components() == null ? null : closedResult.components().get(target.id());
        SimulationResult.ComponentMeasurement openReading = openResult.components() == null ? null : openResult.components().get(target.id());
        double closedCurrent = closedReading == null || closedReading.current() == null ? 0 : Math.abs(closedReading.current());
        double openCurrent = openReading == null || openReading.current() == null ? 0 : Math.abs(openReading.current());
        return closedCurrent > 1e-6 && openCurrent <= 1e-6;
    }

    private static Circuit withSwitchState(Circuit circuit, String componentId, boolean closed) {
        List<CircuitComponent> components = circuit.components().stream().map(component -> {
            if (!componentId.equals(component.id())) return component;
            Map<String, Object> parameters = new HashMap<>(component.params() == null ? Map.of() : component.params());
            parameters.put("closed", closed);
            return new CircuitComponent(component.id(), component.type(), component.x(), component.y(), component.rotation(), parameters);
        }).toList();
        return new Circuit(components, circuit.wires(), circuit.home());
    }

    private static Topology topology(Circuit circuit, List<CatalogComponent> catalog) {
        Map<String, CatalogComponent> definitions = new HashMap<>();
        for (CatalogComponent item : catalog) definitions.put(item.type(), item);
        Map<String, String> parents = new HashMap<>();
        Map<String, List<String>> componentPins = new HashMap<>();
        for (CircuitComponent component : circuit.components()) {
            CatalogComponent definition = definitions.get(component.type());
            if (definition == null || definition.terminals() == null) return null;
            List<String> pins = definition.terminals().stream().map(terminal -> component.id() + ":" + terminal).toList();
            componentPins.put(component.id(), pins);
            pins.forEach(pin -> find(parents, pin));
        }
        for (com.asa.strom.game.domain.CircuitWire wire : circuit.wires()) {
            if (!parents.containsKey(wire.from()) || !parents.containsKey(wire.to())) return null;
            union(parents, wire.from(), wire.to());
        }
        Map<String, List<String>> edges = new HashMap<>();
        Map<String, List<String>> adjacent = new HashMap<>();
        for (CircuitComponent component : circuit.components()) {
            List<String> pins = componentPins.get(component.id());
            if (pins.size() != 2 || Set.of("voltmeter", "capacitor").contains(component.type())
                || ("multimeter".equals(component.type()) && !"current".equals(component.params() == null ? "voltage" : component.params().getOrDefault("mode", "voltage")))) continue;
            String first = find(parents, pins.get(0));
            String second = find(parents, pins.get(1));
            edges.put(component.id(), List.of(first, second));
            adjacent.computeIfAbsent(first, ignored -> new ArrayList<>()).add(component.id());
            adjacent.computeIfAbsent(second, ignored -> new ArrayList<>()).add(component.id());
        }
        Map<String, String> normalized = new HashMap<>();
        parents.keySet().forEach(terminal -> normalized.put(terminal, find(parents, terminal)));
        return new Topology(edges, adjacent, normalized, componentPins);
    }

    private static boolean connectedInSeries(Topology topology, List<String> ids) {
        if (ids == null || ids.size() < 2 || new HashSet<>(ids).size() != ids.size()) return false;
        for (String id : ids) {
            List<String> pair = topology.edges.get(id);
            if (pair == null || pair.get(0).equals(pair.get(1))) return false;
        }
        Set<String> reached = new HashSet<>();
        reached.add(ids.getFirst());
        List<String> firstPair = topology.edges.get(ids.getFirst());
        for (String start : firstPair) {
            String node = start;
            String previous = ids.getFirst();
            Set<String> visited = new HashSet<>(Set.of(previous));
            while (topology.adjacent.getOrDefault(node, List.of()).size() == 2) {
                String next = null;
                for (String candidate : topology.adjacent.get(node)) {
                    if (!candidate.equals(previous)) {
                        next = candidate;
                        break;
                    }
                }
                if (next == null || !visited.add(next)) break;
                reached.add(next);
                List<String> pair = topology.edges.get(next);
                node = pair.get(0).equals(node) ? pair.get(1) : pair.get(0);
                previous = next;
            }
        }
        return reached.containsAll(ids);
    }

    private static boolean connectedInParallel(Topology topology, List<String> ids) {
        if (ids == null || ids.size() < 2 || new HashSet<>(ids).size() != ids.size()) return false;
        List<String> pair = topology.edges.get(ids.getFirst());
        if (pair == null || pair.get(0).equals(pair.get(1))) return false;
        for (String id : ids) {
            List<String> other = topology.edges.get(id);
            if (other == null || !(pair.get(0).equals(other.get(0)) && pair.get(1).equals(other.get(1))
                || pair.get(0).equals(other.get(1)) && pair.get(1).equals(other.get(0)))) return false;
        }
        return true;
    }

    private static String find(Map<String, String> parents, String value) {
        parents.putIfAbsent(value, value);
        String parent = parents.get(value);
        if (!parent.equals(value)) parents.put(value, find(parents, parent));
        return parents.get(value);
    }

    private static void union(Map<String, String> parents, String left, String right) {
        parents.put(find(parents, left), find(parents, right));
    }

    private static CircuitComponent findComponent(Circuit circuit, String id) {
        if (id == null || circuit == null || circuit.components() == null) return null;
        return circuit.components().stream().filter(component -> id.equals(component.id())).findFirst().orElse(null);
    }

    private static Map<String, Object> ruleParameters(ValidationRule rule) {
        Map<String, Object> parameters = new HashMap<>();
        if (rule.type() != null) parameters.put("type", rule.type());
        if (rule.componentId() != null) parameters.put("componentId", rule.componentId());
        if (rule.count() != null) parameters.put("count", rule.count());
        if (rule.minCurrent() != null) parameters.put("minCurrent", rule.minCurrent());
        if (rule.maxCurrent() != null) parameters.put("maxCurrent", rule.maxCurrent());
        if (rule.value() != null) parameters.put("value", rule.value());
        if (rule.tolerance() != null) parameters.put("tolerance", rule.tolerance());
        if (rule.componentIds() != null) parameters.put("componentIds", rule.componentIds());
        if (rule.param() != null) parameters.put("param", rule.param());
        if (rule.mode() != null) parameters.put("mode", rule.mode());
        if (rule.targetComponentId() != null) parameters.put("targetComponentId", rule.targetComponentId());
        if (rule.code() != null) parameters.put("code", rule.code());
        if (rule.from() != null) parameters.put("from", rule.from());
        if (rule.to() != null) parameters.put("to", rule.to());
        if (rule.tripped() != null) parameters.put("tripped", rule.tripped());
        return Map.copyOf(parameters);
    }

    private static double number(Object value) { return value instanceof Number number ? number.doubleValue() : Double.NaN; }
    private static Double asDouble(Object value) { return value instanceof Number number ? number.doubleValue() : null; }
    private static boolean close(Double actual, Double expected, Double tolerance) {
        return actual != null && expected != null && tolerance != null && Double.isFinite(actual) && Double.isFinite(expected)
            && Double.isFinite(tolerance) && tolerance >= 0
            && Math.abs(actual - expected) <= tolerance + Math.ulp(1.0) * Math.max(1, Math.abs(expected));
    }
    private static EngineFailure failure(String code, Map<String, Object> params) { return new EngineFailure(code, params); }

    private record Topology(Map<String, List<String>> edges, Map<String, List<String>> adjacent,
                            Map<String, String> nodeFor, Map<String, List<String>> componentPins) { }
}