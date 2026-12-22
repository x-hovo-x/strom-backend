package com.asa.strom.game.validation;

import com.asa.strom.game.domain.*;

import java.util.*;

public final class CircuitSolver {
    private static final Set<String> SOURCES = Set.of("battery", "generator", "solar", "storage");
    private static final Set<String> RESISTIVE = Set.of("resistor", "bulb", "potentiometer", "ldr", "ntc", "motor", "coil", "heater", "alarm", "blinds");
    private static final Set<String> CONTROLLED = Set.of("switch", "motion", "temperature", "door", "controller");
    private static final Set<String> DIODES = Set.of("diode", "led");
    private static final Set<String> OPEN = Set.of("capacitor", "voltmeter", "transformer");
    private static final Set<String> SIMPLIFIED = Set.of("generator", "solar", "storage", "bulb", "ldr", "ntc", "motor", "coil", "heater", "alarm", "blinds", "diode", "led", "transistor", "relay", "fuse", "breaker", "multimeter", "transformer", "motion", "temperature", "door", "controller");
    private static final double EPSILON = 1e-10;

    public SimulationResult solve(Circuit circuit, List<CatalogComponent> catalog) {
        Result result = new Result();
        try {
            CircuitData data = build(circuit, catalog);
            for (Model model : data.models) {
                result.components.put(model.id, new SimulationResult.ComponentMeasurement(0.0, 0.0, 0.0,
                    Set.of("bulb", "led").contains(model.type) ? false : null,
                    Set.of("fuse", "breaker").contains(model.type) ? false : null, Map.of(), null, null, null, null, null));
                if (SIMPLIFIED.contains(model.type)) result.warn("simplifiedModels", model.id);
                if (Set.of("capacitor", "transformer").contains(model.type)) result.warn("dcOpen", model.id);
            }
            result.nodes = new LinkedHashMap<>();
            data.terminals.forEach((terminal, root) -> result.nodes.put(terminal, 0.0));
            checkSources(data);
            Simulation solution = null;
            Model overloaded = null;
            for (int pass = 0; pass <= data.models.size(); pass++) {
                solution = solveNonlinear(data);
                List<Model> tripping = data.models.stream().filter(model -> Set.of("fuse", "breaker").contains(model.type)
                    && !model.tripped && Math.abs(model.main.current) > number(model.params, "rating", 0.2) * (1 + EPSILON)).toList();
                if (tripping.isEmpty()) break;
                if (overloaded == null) overloaded = tripping.get(0);
                tripping.forEach(model -> model.tripped = true);
            }
            render(result, data, solution);
            Model unsafe = data.models.stream().filter(model -> SOURCES.contains(model.type) && Math.abs(model.main.current) > 20 * (1 + EPSILON)).findFirst().orElse(null);
            Model overdriven = data.models.stream().filter(model -> "led".equals(model.type)
                && model.main.current > number(model.params, "maxCurrent", 0.02) * (1 + EPSILON)).findFirst().orElse(null);
            SimulationResult.SimulationFault fault = unsafe != null ? new SimulationResult.SimulationFault("shortCircuit", unsafe.id)
                : overloaded != null ? new SimulationResult.SimulationFault("overloaded", overloaded.id)
                : overdriven != null ? new SimulationResult.SimulationFault("ledOvercurrent", overdriven.id) : null;
            return result.finish(fault);
        } catch (SolverException exception) {
            return result.finish(new SimulationResult.SimulationFault(exception.code, exception.componentId));
        } catch (RuntimeException exception) {
            return result.finish(new SimulationResult.SimulationFault("invalidCircuit", null));
        }
    }

    private CircuitData build(Circuit circuit, List<CatalogComponent> catalog) {
        Map<String, CatalogComponent> definitions = new HashMap<>();
        for (CatalogComponent component : catalog) definitions.put(component.type(), component);
        Map<String, Integer> terminalIndexes = new LinkedHashMap<>();
        List<Model> models = new ArrayList<>();
        for (CircuitComponent component : circuit.components()) {
            CatalogComponent definition = definitions.get(component.type());
            if (definition == null) throw new SolverException("invalidCircuit", component.id());
            Map<String, Object> params = component.params() == null ? Map.of() : component.params();
            Map<String, Integer> pins = new LinkedHashMap<>();
            for (String terminal : definition.terminals()) {
                String key = component.id() + ":" + terminal;
                int index = terminalIndexes.size();
                terminalIndexes.put(key, index);
                pins.put(terminal, index);
            }
            double resistance = resistance(component.type(), params);
            if (!Double.isFinite(resistance) || resistance <= 0 || !Double.isFinite(1 / resistance)) throw new SolverException("invalidCircuit", component.id());
            Model model = new Model(component.id(), component.type(), params, pins, resistance);
            model.nonlinear = DIODES.contains(model.type) || Set.of("transistor", "relay").contains(model.type);
            model.on = DIODES.contains(model.type);
            models.add(model);
        }
        DisjointSet wires = new DisjointSet(terminalIndexes.size());
        Set<String> wireIds = new HashSet<>();
        for (CircuitWire wire : circuit.wires()) {
            Integer from = terminalIndexes.get(wire.from());
            Integer to = terminalIndexes.get(wire.to());
            if (from == null || to == null || !wireIds.add(wire.id())) throw new SolverException("invalidCircuit", null);
            wires.union(from, to);
        }
        Map<String, Integer> terminals = new LinkedHashMap<>();
        terminalIndexes.forEach((name, index) -> terminals.put(name, wires.find(index)));
        for (Model model : models) model.pins.replaceAll((key, index) -> wires.find(index));
        return new CircuitData(models, terminals, terminalIndexes.size());
    }

    private static double resistance(String type, Map<String, Object> params) {
        double resistance;
        if ("multimeter".equals(type)) {
            resistance = "current".equals(params.getOrDefault("mode", "voltage"))
                ? number(params, "shuntResistance", 0.01) : number(params, "inputResistance", 10_000_000);
        } else {
            resistance = number(params, "resistance", Set.of("ammeter", "fuse", "breaker").contains(type) ? 0.001 : 100);
        }
        if ("ldr".equals(type)) resistance /= Math.max(number(params, "light", 1), 0.001);
        if ("ntc".equals(type)) resistance *= Math.exp(3950 * (1 / (number(params, "temperature", 25) + 273.15) - 1 / 298.15));
        return resistance;
    }

    private void checkSources(CircuitData data) {
        DisjointSet forest = new DisjointSet(data.size);
        Map<Integer, List<PotentialEdge>> graph = new HashMap<>();
        String redundant = null;
        for (Model model : data.models) {
            if (!SOURCES.contains(model.type)) continue;
            int a = pin(model, "p");
            int b = pin(model, "n");
            double voltage = sourceVoltage(model);
            if (a == b) throw new SolverException("shortCircuit", model.id);
            if (!forest.union(a, b)) redundant = model.id;
            graph.computeIfAbsent(a, ignored -> new ArrayList<>()).add(new PotentialEdge(b, -voltage, model.id));
            graph.computeIfAbsent(b, ignored -> new ArrayList<>()).add(new PotentialEdge(a, voltage, model.id));
        }
        Map<Integer, Double> potentials = new HashMap<>();
        for (Integer root : graph.keySet()) {
            if (potentials.containsKey(root)) continue;
            potentials.put(root, 0.0);
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            queue.push(root);
            while (!queue.isEmpty()) {
                int node = queue.pop();
                for (PotentialEdge edge : graph.get(node)) {
                    double next = potentials.get(node) + edge.delta;
                    if (!Double.isFinite(next)) throw new SolverException("singularCircuit", edge.id);
                    if (!potentials.containsKey(edge.to)) {
                        potentials.put(edge.to, next);
                        queue.push(edge.to);
                    } else if (Math.abs(next - potentials.get(edge.to)) > 1e-9 * Math.max(1, Math.max(Math.abs(next), Math.abs(potentials.get(edge.to))))) {
                        throw new SolverException("conflictingSources", edge.id);
                    }
                }
            }
        }
        if (redundant != null) throw new SolverException("singularCircuit", redundant);
    }

    private Simulation solveNonlinear(CircuitData data) {
        List<Model> nonlinear = data.models.stream().filter(model -> model.nonlinear).toList();
        Set<String> seen = new HashSet<>();
        for (int iteration = 0; iteration < 128; iteration++) {
            String signature = nonlinear.stream().map(model -> model.on ? "1" : "0").reduce("", String::concat);
            if (!seen.add(signature)) throw new SolverException("nonConvergence", null);
            Simulation solution = solveNetwork(data);
            boolean changed = false;
            for (Model model : nonlinear) {
                boolean next;
                if (DIODES.contains(model.type)) {
                    double threshold = number(model.params, "forwardVoltage", "led".equals(model.type) ? 2 : 0.7);
                    double overdrive = (model.main.voltage - threshold) / number(model.params, "onResistance", 1);
                    next = model.on ? overdrive >= -EPSILON : overdrive > EPSILON;
                } else if ("relay".equals(model.type)) {
                    next = Math.abs(model.main.voltage) >= number(model.params, "pickupVoltage", 3);
                } else {
                    int base = pin(model, "b");
                    int emitter = pin(model, "e");
                    next = solution.groups.find(base) == solution.groups.find(emitter)
                        && solution.voltages[base] - solution.voltages[emitter] >= number(model.params, "thresholdVoltage", 0.7);
                }
                if (next != model.on) changed = true;
                model.on = next;
            }
            if (!changed) return solution;
        }
        throw new SolverException("nonConvergence", null);
    }

    private Simulation solveNetwork(CircuitData data) {
        List<Branch> branches = makeBranches(data.models);
        List<Branch> active = branches.stream().filter(branch -> branch.source || branch.resistance != null).toList();
        DisjointSet groups = new DisjointSet(data.size);
        for (Branch branch : active) groups.union(branch.a, branch.b);
        Map<Integer, Island> islands = new LinkedHashMap<>();
        for (Integer root : new LinkedHashSet<>(data.terminals.values())) {
            int group = groups.find(root);
            islands.computeIfAbsent(group, ignored -> new Island()).nodes.add(root);
        }
        for (Branch branch : active) {
            Island island = islands.get(groups.find(branch.a));
            island.branches.add(branch);
            if (branch.source) island.sources.add(branch);
        }
        double[] voltages = new double[data.size];
        Set<Integer> sourcedGroups = new HashSet<>();
        for (Map.Entry<Integer, Island> entry : islands.entrySet()) {
            Island island = entry.getValue();
            if (island.sources.isEmpty()) continue;
            sourcedGroups.add(entry.getKey());
            int ground = island.sources.get(0).b;
            List<Integer> unknowns = island.nodes.stream().filter(node -> node != ground).toList();
            Map<Integer, Integer> indexes = new HashMap<>();
            for (int i = 0; i < unknowns.size(); i++) indexes.put(unknowns.get(i), i);
            int dimension = unknowns.size() + island.sources.size();
            double[][] matrix = new double[dimension][dimension];
            double[] rhs = new double[dimension];
            for (Branch branch : island.branches) {
                if (branch.source || branch.a == branch.b) continue;
                double conductance = 1 / branch.resistance;
                Integer a = indexes.get(branch.a);
                Integer b = indexes.get(branch.b);
                stamp(matrix, a, a, conductance);
                stamp(matrix, b, b, conductance);
                stamp(matrix, a, b, -conductance);
                stamp(matrix, b, a, -conductance);
                if (a != null) rhs[a] += conductance * branch.offset;
                if (b != null) rhs[b] -= conductance * branch.offset;
            }
            for (int sourceIndex = 0; sourceIndex < island.sources.size(); sourceIndex++) {
                Branch branch = island.sources.get(sourceIndex);
                int currentIndex = unknowns.size() + sourceIndex;
                Integer a = indexes.get(branch.a);
                Integer b = indexes.get(branch.b);
                stamp(matrix, a, currentIndex, 1);
                stamp(matrix, b, currentIndex, -1);
                stamp(matrix, currentIndex, a, 1);
                stamp(matrix, currentIndex, b, -1);
                rhs[currentIndex] = branch.voltage;
            }
            double[] solution = solveLinear(matrix, rhs);
            for (int i = 0; i < unknowns.size(); i++) voltages[unknowns.get(i)] = solution[i];
            for (int i = 0; i < island.sources.size(); i++) island.sources.get(i).current = solution[unknowns.size() + i];
        }
        for (Branch source : active.stream().filter(branch -> branch.source).toList()) {
            DisjointSet alternate = new DisjointSet(data.size);
            for (Branch branch : active) if (branch != source) alternate.union(branch.a, branch.b);
            if (alternate.find(source.a) != alternate.find(source.b)) source.current = 0;
        }
        for (Branch branch : branches) {
            branch.voltage = voltages[branch.a] - voltages[branch.b];
            if (branch.source) {
                // The MNA current is defined from the source's positive terminal toward its negative terminal.
            } else if (branch.resistance == null || !sourcedGroups.contains(groups.find(branch.a))) branch.current = 0;
            else branch.current = (branch.voltage - branch.offset) / branch.resistance;
            if (DIODES.contains(branch.model.type) && branch.current < 0 && branch.current >= -EPSILON) branch.current = 0;
            branch.power = branch.voltage * branch.current;
            if (!Double.isFinite(branch.voltage) || !Double.isFinite(branch.current) || !Double.isFinite(branch.power)) {
                throw new SolverException("singularCircuit", branch.model.id);
            }
        }
        for (Model model : data.models) {
            model.main = branches.stream().filter(branch -> branch.model == model && !branch.contact).findFirst().orElseThrow();
            model.contactBranch = branches.stream().filter(branch -> branch.model == model && branch.contact).findFirst().orElse(null);
        }
        return new Simulation(voltages, groups, sourcedGroups);
    }

    private List<Branch> makeBranches(List<Model> models) {
        List<Branch> branches = new ArrayList<>();
        for (Model model : models) {
            double resistance = model.resistance;
            double offset = 0;
            if (OPEN.contains(model.type) || (Set.of("fuse", "breaker").contains(model.type) && model.tripped)) resistance = Double.NaN;
            if (CONTROLLED.contains(model.type)) resistance = bool(model.params, "closed", true) ? number(model.params, "onResistance", 0.001) : Double.NaN;
            if (DIODES.contains(model.type)) {
                resistance = model.on ? number(model.params, "onResistance", 1) : Double.NaN;
                offset = model.on ? number(model.params, "forwardVoltage", "led".equals(model.type) ? 2 : 0.7) : 0;
            }
            if ("transistor".equals(model.type)) resistance = model.on ? number(model.params, "onResistance", 1) : Double.NaN;
            boolean source = SOURCES.contains(model.type);
            int a = "transistor".equals(model.type) ? pin(model, "c") : pin(model, "p");
            int b = "transistor".equals(model.type) ? pin(model, "e") : pin(model, "n");
            double voltage = source ? sourceVoltage(model) : 0;
            Branch main = new Branch(model, source, a, b, Double.isNaN(resistance) ? null : resistance, offset, voltage, false);
            model.main = main;
            branches.add(main);
            if ("relay".equals(model.type)) {
                Branch contact = new Branch(model, false, pin(model, "com"), pin(model, "no"), model.on ? number(model.params, "onResistance", 0.001) : null, 0, 0, true);
                model.contactBranch = contact;
                branches.add(contact);
            }
        }
        return branches;
    }

    private void render(Result result, CircuitData data, Simulation solution) {
        for (Model model : data.models) {
            Branch main = model.main;
            Branch contact = model.contactBranch;
            double power = main.power + (contact == null ? 0 : contact.power);
            Map<String, Double> terminalCurrents = new LinkedHashMap<>();
            for (String name : model.pins.keySet()) terminalCurrents.put(name, 0.0);
            if ("transistor".equals(model.type)) {
                terminalCurrents.put("c", main.current);
                terminalCurrents.put("e", -main.current);
            } else {
                terminalCurrents.put("p", main.current);
                terminalCurrents.put("n", -main.current);
            }
            if (contact != null) {
                terminalCurrents.put("com", contact.current);
                terminalCurrents.put("no", -contact.current);
            }
            Boolean lit = Set.of("bulb", "led").contains(model.type)
                ? ("led".equals(model.type) ? main.current > EPSILON : power > EPSILON) : null;
            Boolean tripped = Set.of("fuse", "breaker").contains(model.type) ? model.tripped : null;
            String meterMode = "multimeter".equals(model.type) ? String.valueOf(model.params.getOrDefault("mode", "voltage")) : null;
            Double meterRange = "multimeter".equals(model.type) ? number(model.params, "range", "current".equals(meterMode) ? 0.2 : 20) : null;
            Double meterReading = "multimeter".equals(model.type) ? Math.abs("current".equals(meterMode) ? main.current : main.voltage) : null;
            Boolean overrange = meterReading == null ? null : meterReading > meterRange * (1 + EPSILON);
            result.components.put(model.id, new SimulationResult.ComponentMeasurement(clean(main.voltage), clean(main.current), clean(power), lit,
                tripped, terminalCurrents, meterMode, meterRange, meterReading, overrange, null));
            if (Boolean.TRUE.equals(overrange)) result.warn("measurementOverrange", model.id);
            if (model.pins.values().stream().anyMatch(pin -> !solution.sourcedGroups.contains(solution.groups.find(pin)))) result.warn("floatingIsland", model.id);
            if ("transistor".equals(model.type) && solution.groups.find(pin(model, "b")) != solution.groups.find(pin(model, "e"))) result.warn("floatingControl", model.id);
        }
        data.terminals.forEach((terminal, root) -> result.nodes.put(terminal, clean(solution.voltages[root])));
        double sourceCurrent = data.models.stream().filter(model -> SOURCES.contains(model.type)).mapToDouble(model -> Math.abs(model.main.current)).sum();
        double totalPower = result.components.values().stream().mapToDouble(measurement -> Math.max(0, measurement.power())).sum();
        long sources = data.models.stream().filter(model -> SOURCES.contains(model.type)).count();
        Double equivalentResistance = sources == 1 && sourceCurrent > 0
            ? sourceVoltage(data.models.stream().filter(model -> SOURCES.contains(model.type)).findFirst().orElseThrow()) / sourceCurrent : null;
        if (!Double.isFinite(sourceCurrent) || !Double.isFinite(totalPower) || (equivalentResistance != null && !Double.isFinite(equivalentResistance))) {
            throw new SolverException("singularCircuit", null);
        }
        result.sourceCurrent = sourceCurrent;
        result.totalPower = totalPower;
        result.equivalentResistance = equivalentResistance;
    }

    private static List<Branch> makeBranches(CircuitData data) {
        return new CircuitSolver().makeBranches(data.models);
    }

    private static void stamp(double[][] matrix, Integer row, Integer column, double value) {
        if (row != null && column != null) matrix[row][column] += value;
    }

    private static double[] solveLinear(double[][] matrix, double[] rhs) {
        int size = rhs.length;
        double[][] original = new double[size][];
        double[] originalRhs = rhs.clone();
        double[] scales = new double[size];
        for (int row = 0; row < size; row++) {
            original[row] = matrix[row].clone();
            for (double value : matrix[row]) scales[row] = Math.max(scales[row], Math.abs(value));
        }
        for (int column = 0; column < size; column++) {
            int pivot = column;
            for (int row = column + 1; row < size; row++) {
                if (ratio(matrix[row][column], scales[row]) > ratio(matrix[pivot][column], scales[pivot])) pivot = row;
            }
            if (scales[pivot] == 0 || ratio(matrix[pivot][column], scales[pivot]) < 1e-12) throw new SolverException("singularCircuit", null);
            double[] matrixRow = matrix[column]; matrix[column] = matrix[pivot]; matrix[pivot] = matrixRow;
            double right = rhs[column]; rhs[column] = rhs[pivot]; rhs[pivot] = right;
            double scale = scales[column]; scales[column] = scales[pivot]; scales[pivot] = scale;
            for (int row = column + 1; row < size; row++) {
                double factor = matrix[row][column] / matrix[column][column];
                matrix[row][column] = 0;
                for (int k = column + 1; k < size; k++) matrix[row][k] -= factor * matrix[column][k];
                rhs[row] -= factor * rhs[column];
            }
        }
        double[] solution = new double[size];
        for (int row = size - 1; row >= 0; row--) {
            double value = rhs[row];
            for (int column = row + 1; column < size; column++) value -= matrix[row][column] * solution[column];
            solution[row] = value / matrix[row][row];
            if (!Double.isFinite(solution[row])) throw new SolverException("singularCircuit", null);
        }
        for (int row = 0; row < size; row++) {
            double sum = 0;
            double magnitude = Math.abs(originalRhs[row]);
            for (int column = 0; column < size; column++) {
                double term = original[row][column] * solution[column];
                sum += term;
                magnitude += Math.abs(term);
            }
            if (!Double.isFinite(sum) || Math.abs(sum - originalRhs[row]) > 1e-8 * Math.max(1, magnitude)) throw new SolverException("singularCircuit", null);
        }
        return solution;
    }

    private static double ratio(double value, double scale) { return scale == 0 ? 0 : Math.abs(value) / scale; }
    private static int pin(Model model, String name) {
        Integer pin = model.pins.get(name);
        if (pin == null) throw new SolverException("invalidCircuit", model.id);
        return pin;
    }
    private static double sourceVoltage(Model model) {
        double voltage = number(model.params, "voltage", 9);
        return "solar".equals(model.type) ? voltage * number(model.params, "light", 1) : voltage;
    }
    private static double number(Map<String, Object> params, String key, double fallback) {
        Object value = params.get(key);
        return value instanceof Number number ? number.doubleValue() : fallback;
    }
    private static boolean bool(Map<String, Object> params, String key, boolean fallback) {
        Object value = params.get(key);
        return value instanceof Boolean bool ? bool : fallback;
    }
    private static double clean(double value) { return value == 0 ? 0 : value; }

    private record CircuitData(List<Model> models, Map<String, Integer> terminals, int size) { }
    private record PotentialEdge(int to, double delta, String id) { }
    private record Simulation(double[] voltages, DisjointSet groups, Set<Integer> sourcedGroups) { }
    private static final class Island { private final List<Integer> nodes = new ArrayList<>(); private final List<Branch> branches = new ArrayList<>(); private final List<Branch> sources = new ArrayList<>(); }
    private static final class Branch {
        private final Model model; private final boolean source; private final int a; private final int b;
        private final Double resistance; private final double offset; private final boolean contact; private double voltage;
        private double current; private double power;
        private Branch(Model model, boolean source, int a, int b, Double resistance, double offset, double voltage, boolean contact) {
            this.model = model; this.source = source; this.a = a; this.b = b; this.resistance = resistance;
            this.offset = offset; this.voltage = voltage; this.contact = contact;
        }
    }
    private static final class Model {
        private final String id; private final String type; private final Map<String, Object> params; private final Map<String, Integer> pins; private final double resistance;
        private boolean nonlinear; private boolean on; private boolean tripped; private Branch main; private Branch contactBranch;
        private Model(String id, String type, Map<String, Object> params, Map<String, Integer> pins, double resistance) {
            this.id = id; this.type = type; this.params = params; this.pins = pins; this.resistance = resistance;
        }
    }
    private static final class DisjointSet {
        private final int[] parent; private final byte[] rank;
        private DisjointSet(int size) { parent = new int[size]; rank = new byte[size]; for (int i = 0; i < size; i++) parent[i] = i; }
        private int find(int value) { if (parent[value] != value) parent[value] = find(parent[value]); return parent[value]; }
        private boolean union(int left, int right) {
            left = find(left); right = find(right); if (left == right) return false;
            if (rank[left] < rank[right]) { int swap = left; left = right; right = swap; }
            parent[right] = left; if (rank[left] == rank[right]) rank[left]++; return true;
        }
    }
    private static final class SolverException extends RuntimeException {
        private final String code; private final String componentId;
        private SolverException(String code, String componentId) { this.code = code; this.componentId = componentId; }
    }
    private static final class Result {
        private final List<SimulationResult.SimulationWarning> warnings = new ArrayList<>();
        private Map<String, SimulationResult.ComponentMeasurement> components = new LinkedHashMap<>();
        private Map<String, Double> nodes = new LinkedHashMap<>();
        private Double sourceCurrent = 0.0; private Double totalPower = 0.0; private Double equivalentResistance;
        private void warn(String code, String componentId) {
            if (warnings.stream().noneMatch(warning -> code.equals(warning.code()) && java.util.Objects.equals(componentId, warning.componentId()))) {
                warnings.add(new SimulationResult.SimulationWarning(code, componentId, Map.of()));
            }
        }
        private SimulationResult finish(SimulationResult.SimulationFault fault) {
            return new SimulationResult(fault == null, fault, List.copyOf(warnings), Map.copyOf(components), Map.copyOf(nodes), sourceCurrent, totalPower, equivalentResistance);
        }
    }
}