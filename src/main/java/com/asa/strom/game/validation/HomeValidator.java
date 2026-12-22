package com.asa.strom.game.validation;

import com.asa.strom.game.domain.*;

import java.util.*;
import java.util.regex.Pattern;

public final class HomeValidator {
    private static final List<String> ROOMS = List.of("living", "kitchen", "bedroom", "bathroom", "hallway", "garage", "garden");
    private static final Set<String> SENSORS = Set.of("motion", "dark", "temperature", "door", "window");
    private static final Set<String> LOADS = Set.of("light", "heater", "alarm", "blinds");
    private static final Map<String, Double> LOAD_POWER = Map.of("light", 10.0, "heater", 1000.0, "alarm", 15.0, "blinds", 5.0);
    private static final Pattern IDENTIFIER = Pattern.compile("[\\w-]{1,80}");

    public List<EngineFailure> validate(CampaignLevel level, HomeDesign input) {
        int mission = mission(level);
        if (mission < 1 || mission > 10) return List.of(failure("homeMission", Map.of("mission", mission)));
        Home home = normalize(input);
        if (!home.valid) return home.failures;
        if (home.devices.size() > 32 || home.connections.size() > 64 || home.rules.size() > 16) {
            return List.of(failure("homeLimit", Map.of()));
        }
        if (home.rules.stream().anyMatch(rule -> !home.connectedRules.contains(rule.id()))) return disconnectedFailures(home);
        if (mission <= 2) {
            Set<String> manualRooms = manualRooms(home);
            if (mission == 1 && manualRooms.contains("living")) return List.of();
            if (mission == 2 && manualRooms.size() >= 3) return List.of();
            return manualFailures(home, mission, manualRooms);
        }
        List<String> required = requiredCapabilities(mission);
        List<Environment> environments = scenarios(home);
        Map<Integer, Map<String, Boolean>> scenarioResults = new HashMap<>();
        for (int i = 0; i < environments.size(); i++) scenarioResults.put(i, simulate(home, environments.get(i)).onByDevice);
        List<EngineFailure> failures = new ArrayList<>();
        for (String capability : required) failures.addAll(capabilityFailures(home, environments, scenarioResults, capability));
        if (mission >= 9 && !sourceSavings(home, "solar")) failures.add(failure("homeEnergyContribution", Map.of("action", "solar")));
        if (mission == 10 && !sourceSavings(home, "storage")) failures.add(failure("homeEnergyContribution", Map.of("action", "storage")));
        if (mission == 10) {
            for (String room : ROOMS) if (home.devices.stream().noneMatch(device -> room.equals(device.room()) && "light".equals(device.type()))) {
                failures.add(failure("homeRoomLightingMissing", Map.of("room", room)));
            }
        }
        return failures;
    }

    public EngineScore.EfficiencyAssessment assessEfficiency(CampaignLevel level, HomeDesign input) {
        Home home = normalize(input);
        if (home.devices.size() > 32 || home.connections.size() > 64 || home.rules.size() > 16) {
            return new EngineScore.EfficiencyAssessment(false, 0, List.of(), List.of(), List.of(), true);
        }
        if (!validate(level, input).isEmpty()) return new EngineScore.EfficiencyAssessment(false, 0, List.of(), List.of(), List.of(), false);
        List<EngineScore.RemovableDevice> removable = new ArrayList<>();
        for (HomeDevice device : home.devices) {
            HomeDesign candidate = withoutDevice(input, device.id());
            if (validate(level, candidate).isEmpty()) removable.add(new EngineScore.RemovableDevice(device.id(), device.type(), device.room()));
        }
        Set<String> requiredLinks = new HashSet<>();
        for (HomeRule rule : home.rules) {
            requiredLinks.add(rule.sensorId() + ">" + rule.controllerId());
            if (rule.darkSensorId() != null && !rule.darkSensorId().isBlank()) requiredLinks.add(rule.darkSensorId() + ">" + rule.controllerId());
            requiredLinks.add(rule.controllerId() + ">" + rule.actuatorId());
        }
        List<String> unused = home.connections.stream().filter(link -> !requiredLinks.contains(link.from() + ">" + link.to())).map(HomeConnection::id).toList();
        Set<String> requiredActions = switch (mission(level)) {
            case 3, 4 -> Set.of("light");
            case 5 -> Set.of("heater");
            case 6 -> Set.of("alarm");
            case 7 -> Set.of("blinds");
            case 8 -> Set.of("light", "alarm");
            case 9 -> Set.of("light", "heater", "alarm");
            case 10 -> Set.of("light", "heater", "alarm", "blinds");
            default -> Set.of();
        };
        Map<String, Integer> ruleCounts = new HashMap<>();
        for (HomeRule rule : home.rules) {
            HomeDevice actuator = findDevice(home, rule.actuatorId());
            if (actuator != null && requiredActions.contains(actuator.type())) ruleCounts.merge(actuator.id(), 1, Integer::sum);
        }
        List<String> redundantRules = new ArrayList<>();
        for (HomeRule rule : home.rules) {
            HomeDevice actuator = findDevice(home, rule.actuatorId());
            if (actuator == null || !requiredActions.contains(actuator.type()) || ruleCounts.getOrDefault(actuator.id(), 0) <= 1) redundantRules.add(rule.id());
        }
        return new EngineScore.EfficiencyAssessment(removable.isEmpty() && unused.isEmpty() && redundantRules.isEmpty(),
            0, List.copyOf(removable), unused, redundantRules, false);
    }

    private static HomeDesign withoutDevice(HomeDesign source, String id) {
        List<HomeDevice> devices = source.devices().stream().filter(device -> !id.equals(device.id())).toList();
        List<HomeConnection> connections = source.connections().stream().filter(link -> !id.equals(link.from()) && !id.equals(link.to())).toList();
        List<HomeRule> rules = source.rules().stream().filter(rule -> !id.equals(rule.sensorId()) && !id.equals(rule.darkSensorId())
            && !id.equals(rule.controllerId()) && !id.equals(rule.actuatorId())).toList();
        return new HomeDesign(source.version(), devices, connections, rules, source.environment(), source.targetTemperature());
    }

    private static int mission(CampaignLevel level) {
        if (level == null || level.validationRules() == null) return 0;
        List<Integer> values = level.validationRules().stream().filter(rule -> rule != null && "homeMission".equals(rule.kind()))
            .map(rule -> rule.mission() == null ? 0 : rule.mission()).toList();
        return values.size() == 1 ? values.get(0) : 0;
    }

    private static Home normalize(HomeDesign input) {
        if (input == null || input.devices() == null || input.rules() == null || input.connections() == null
            || input.devices().size() > 128 || input.rules().size() > 256 || input.connections().size() > 256) {
            return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
        }
        double targetTemperature = input.targetTemperature() == null ? 21 : input.targetTemperature();
        if (!bounded(targetTemperature, 5, 35)) return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
        Map<String, HomeDevice> devices = new HashMap<>();
        for (HomeDevice device : input.devices()) {
            if (device == null || !identifier(device.id()) || devices.containsKey(device.id()) || device.room() == null
                || !ROOMS.contains(device.room()) || device.type() == null
                || !(LOADS.contains(device.type()) || Set.of("solar", "storage", "sensor", "controller").contains(device.type()))
                || (device.enabled() != null && !Boolean.TRUE.equals(device.enabled()) && !Boolean.FALSE.equals(device.enabled()))
                || ("sensor".equals(device.type()) && (device.sensor() == null || !SENSORS.contains(device.sensor())))) {
                return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
            }
            devices.put(device.id(), device);
        }
        Set<String> connectionIds = new HashSet<>();
        Set<String> linkPairs = new HashSet<>();
        Set<String> links = new HashSet<>();
        List<HomeConnection> connections = input.connections();
        for (HomeConnection link : connections) {
            if (link == null || !identifier(link.id()) || !connectionIds.add(link.id()) || !identifier(link.from()) || !identifier(link.to())
                || link.from().equals(link.to())) return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
            String pair = link.from() + ">" + link.to();
            if (!linkPairs.add(pair)) return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
            HomeDevice from = devices.get(link.from());
            HomeDevice to = devices.get(link.to());
            if (from == null || to == null) return Home.invalid(List.of(failure("homeDisconnectedSignal", Map.of())));
            if (!("sensor".equals(from.type()) && "controller".equals(to.type()))
                && !("controller".equals(from.type()) && LOADS.contains(to.type()))) {
                return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
            }
            links.add(pair);
        }
        Set<String> ruleIds = new HashSet<>();
        Set<String> connectedRules = new HashSet<>();
        List<HomeRule> rules = input.rules();
        for (HomeRule rule : rules) {
            if (rule == null || !identifier(rule.id()) || !ruleIds.add(rule.id()) || !identifier(rule.sensorId())
                || !identifier(rule.controllerId()) || !identifier(rule.actuatorId())
                || (rule.darkSensorId() != null && !rule.darkSensorId().isBlank() && !identifier(rule.darkSensorId()))
                || (rule.threshold() != null && !bounded(rule.threshold(), -50, 60))) {
                return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
            }
            HomeDevice sensor = devices.get(rule.sensorId());
            HomeDevice darkSensor = rule.darkSensorId() == null || rule.darkSensorId().isBlank() ? null : devices.get(rule.darkSensorId());
            HomeDevice controller = devices.get(rule.controllerId());
            HomeDevice actuator = devices.get(rule.actuatorId());
            if (sensor != null && controller != null && actuator != null && "sensor".equals(sensor.type())
                && SENSORS.contains(sensor.sensor()) && "controller".equals(controller.type()) && LOADS.contains(actuator.type())
                && (darkSensor == null || ("sensor".equals(darkSensor.type()) && "dark".equals(darkSensor.sensor())))
                && links.contains(sensor.id() + ">" + controller.id())
                && (darkSensor == null || links.contains(darkSensor.id() + ">" + controller.id()))
                && links.contains(controller.id() + ">" + actuator.id())) connectedRules.add(rule.id());
        }
        boolean security = input.environment() == null || input.environment().security() == null || input.environment().security();
        double solar = input.environment() == null || input.environment().solar() == null ? 0.7 : input.environment().solar();
        if (!bounded(solar, 0, 1)) return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
        Map<String, EnvironmentRoom> roomEnvironments = new HashMap<>();
        for (String room : ROOMS) {
            HomeRoomEnvironment environment = input.environment() == null || input.environment().rooms() == null
                ? null : input.environment().rooms().get(room);
            roomEnvironments.put(room, new EnvironmentRoom(environment == null || environment.motion() == null ? false : environment.motion(),
                environment == null || environment.dark() == null ? false : environment.dark(),
                environment == null || environment.temperature() == null ? 18 : environment.temperature(),
                environment == null || environment.door() == null ? false : environment.door(),
                environment == null || environment.window() == null ? false : environment.window()));
        }
        HomeEnvironment environment = input.environment();
        if (environment != null && (environment.motion() != null || environment.dark() != null || environment.temperature() != null
            || environment.door() != null || environment.window() != null)) {
            for (String room : ROOMS) {
                EnvironmentRoom previous = roomEnvironments.get(room);
                roomEnvironments.put(room, new EnvironmentRoom(environment.motion() == null ? previous.motion : environment.motion(),
                    environment.dark() == null ? previous.dark : environment.dark(), environment.temperature() == null ? previous.temperature : environment.temperature(),
                    environment.door() == null ? previous.door : environment.door(), environment.window() == null ? previous.window : environment.window()));
            }
        }
        for (EnvironmentRoom value : roomEnvironments.values()) if (!bounded(value.temperature, -50, 60)) {
            return Home.invalid(List.of(failure("homeInvalidConfiguration", Map.of())));
        }
        return new Home(true, null, List.copyOf(input.devices()), List.copyOf(connections), List.copyOf(rules), Map.copyOf(devices),
            Set.copyOf(links), Set.copyOf(connectedRules), Map.copyOf(roomEnvironments), security, solar, targetTemperature);
    }

    private static List<EngineFailure> disconnectedFailures(Home home) {
        return List.of(failure("homeDisconnectedRule", Map.of()));
    }

    private static List<String> requiredCapabilities(int mission) {
        return switch (mission) {
            case 3 -> List.of("motion"); case 4 -> List.of("night"); case 5 -> List.of("heat"); case 6 -> List.of("security");
            case 7 -> List.of("blinds"); case 8 -> List.of("motion", "security");
            case 9 -> List.of("night", "heat", "security"); case 10 -> List.of("night", "heat", "security", "blinds");
            default -> List.of();
        };
    }

    private static Set<String> manualRooms(Home home) {
        Environment environment = currentEnvironment(home);
        HomeSimulation simulation = simulate(home, environment);
        Set<String> result = new HashSet<>();
        for (String room : ROOMS) {
            List<HomeDevice> lights = home.devices.stream().filter(device -> room.equals(device.room()) && "light".equals(device.type())).toList();
            if (lights.isEmpty() || lights.stream().anyMatch(light -> home.rules.stream().anyMatch(rule -> home.connectedRules.contains(rule.id()) && light.id().equals(rule.actuatorId())))) continue;
            if (lights.stream().anyMatch(light -> !simulation.onByDevice.getOrDefault(light.id(), false))) continue;
            if (lights.stream().allMatch(light -> simulate(home.withDeviceEnabled(light.id(), false), environment).onByDevice.getOrDefault(light.id(), false) == false)
                && lights.stream().allMatch(light -> simulate(home.withDeviceEnabled(light.id(), true), environment).onByDevice.getOrDefault(light.id(), false))) result.add(room);
        }
        return result;
    }

    private static List<EngineFailure> manualFailures(Home home, int mission, Set<String> completedRooms) {
        if (mission == 1) {
            List<HomeDevice> lights = home.devices.stream().filter(device -> "living".equals(device.room()) && "light".equals(device.type())).toList();
            if (lights.isEmpty()) return List.of(failure("homeRoomDeviceMissing", Map.of("action", "light", "room", "living")));
            if (lights.stream().anyMatch(light -> home.rules.stream().anyMatch(rule -> home.connectedRules.contains(rule.id()) && light.id().equals(rule.actuatorId())))) {
                return List.of(failure("homeManualControl", Map.of("room", "living")));
            }
            return List.of(failure("homeManualLighting", Map.of("room", "living")));
        }
        List<EngineFailure> failures = new ArrayList<>();
        for (String room : ROOMS) {
            if (completedRooms.contains(room)) continue;
            List<HomeDevice> lights = home.devices.stream().filter(device -> room.equals(device.room()) && "light".equals(device.type())).toList();
            String code = lights.isEmpty() ? "homeRoomDeviceMissing"
                : lights.stream().anyMatch(light -> home.rules.stream().anyMatch(rule -> home.connectedRules.contains(rule.id()) && light.id().equals(rule.actuatorId())))
                    ? "homeManualControl" : "homeManualLighting";
            failures.add(failure(code, Map.of("action", "light", "room", room)));
            if (failures.size() >= 3 - completedRooms.size()) break;
        }
        return failures;
    }

    private static List<EngineFailure> capabilityFailures(Home home, List<Environment> environments,
                                                          Map<Integer, Map<String, Boolean>> actual, String capability) {
        String action = switch (capability) { case "heat" -> "heater"; case "security" -> "alarm"; case "blinds" -> "blinds"; default -> "light"; };
        List<HomeDevice> devices = home.devices.stream().filter(device -> action.equals(device.type())).toList();
        if (devices.isEmpty()) return List.of(failure("homeDeviceMissing", Map.of("action", action)));
        EngineFailure mismatch = null;
        for (HomeDevice device : devices) {
            List<HomeRule> rules = home.rules.stream().filter(rule -> device.id().equals(rule.actuatorId()) && home.connectedRules.contains(rule.id())).toList();
            List<HomeRule> supported = rules.stream().filter(rule -> supports(rule, home, capability)).toList();
            boolean hasRequired = supported.stream().anyMatch(rule -> !"security".equals(capability) || "door".equals(home.devicesById.get(rule.sensorId()).sensor()));
            int mismatchIndex = -1;
            for (int i = 0; i < environments.size(); i++) {
                Environment env = environments.get(i);
                boolean expected = supported.stream().anyMatch(rule -> condition(rule, home, env)
                    && (!"alarm".equals(action) || env.security));
                boolean isOn = actual.getOrDefault(i, Map.of()).getOrDefault(device.id(), false);
                if (expected != isOn) { mismatchIndex = i; break; }
            }
            if (mismatchIndex < 0 && !supported.isEmpty() && hasRequired) return List.of();
            if (mismatch == null) {
                Environment env = mismatchIndex < 0 ? environments.getFirst() : environments.get(mismatchIndex);
                boolean expected = supported.stream().anyMatch(rule -> condition(rule, home, env)
                    && (!"alarm".equals(action) || env.security));
                mismatch = failure("homeBehaviorMismatch", Map.of("action", action, "room", device.room(),
                    "scenario", scenario(capability, env, home.targetTemperature), "expected", expected ? "on" : "off",
                    "actual", actual.getOrDefault(mismatchIndex < 0 ? 0 : mismatchIndex, Map.of()).getOrDefault(device.id(), false) ? "on" : "off"));
            }
        }
        return List.of(mismatch == null ? failure("homeBehaviorMismatch", Map.of("action", action, "room", devices.getFirst().room(),
            "scenario", "still", "expected", "on", "actual", "off")) : mismatch);
    }

    private static boolean supports(HomeRule rule, Home home, String capability) {
        HomeDevice sensor = home.devicesById.get(rule.sensorId());
        HomeDevice dark = rule.darkSensorId() == null ? null : home.devicesById.get(rule.darkSensorId());
        if (sensor == null || !"sensor".equals(sensor.type())) return false;
        return switch (capability) {
            case "motion" -> "motion".equals(sensor.sensor()) && dark == null;
            case "night" -> "motion".equals(sensor.sensor()) && dark != null && "dark".equals(dark.sensor());
            case "heat" -> "temperature".equals(sensor.sensor()) && (rule.threshold() == null || Math.abs(rule.threshold() - home.targetTemperature) < 1e-9) && dark == null;
            case "security" -> Set.of("door", "window").contains(sensor.sensor()) && dark == null;
            case "blinds" -> "dark".equals(sensor.sensor()) && dark == null;
            default -> false;
        };
    }

    private static List<Environment> scenarios(Home home) {
        Set<String> sensorRooms = new HashSet<>();
        for (HomeRule rule : home.rules) {
            HomeDevice sensor = home.devicesById.get(rule.sensorId());
            HomeDevice dark = rule.darkSensorId() == null ? null : home.devicesById.get(rule.darkSensorId());
            if (sensor != null) sensorRooms.add(sensor.room());
            if (dark != null) sensorRooms.add(dark.room());
        }
        if (sensorRooms.isEmpty()) sensorRooms.add(ROOMS.getFirst());
        Set<Double> temperatures = new java.util.TreeSet<>(List.of(-50.0, home.targetTemperature - 1, home.targetTemperature, home.targetTemperature + 1, 60.0));
        for (HomeRule rule : home.rules) if (rule.threshold() != null) temperatures.add(rule.threshold());
        List<Double> values = temperatures.stream().filter(value -> bounded(value, -50, 60)).toList();
        List<Environment> environments = new ArrayList<>();
        for (double temperature : values) {
            for (int mask = 0; mask < 32; mask++) {
                EnvironmentRoom signal = new EnvironmentRoom((mask & 1) != 0, (mask & 2) != 0, temperature, (mask & 4) != 0, (mask & 8) != 0);
                for (String room : sensorRooms) {
                    Map<String, EnvironmentRoom> rooms = defaultRooms(22);
                    rooms.put(room, signal);
                    for (boolean security : List.of(false, true)) environments.add(new Environment(rooms, security, 1));
                }
                if (sensorRooms.size() > 1) {
                    Map<String, EnvironmentRoom> rooms = defaultRooms(22);
                    for (String room : sensorRooms) rooms.put(room, signal);
                    for (boolean security : List.of(false, true)) environments.add(new Environment(rooms, security, 1));
                }
            }
        }
        return environments;
    }

    private static boolean condition(HomeRule rule, Home home, Environment environment) {
        HomeDevice sensor = home.devicesById.get(rule.sensorId());
        if (sensor == null || !home.connectedRules.contains(rule.id())) return false;
        EnvironmentRoom values = environment.rooms.get(sensor.room());
        Object primary = sensorValue(sensor, values);
        boolean matches = "temperature".equals(sensor.sensor()) ? (double) primary < (rule.threshold() == null ? home.targetTemperature : rule.threshold()) : (boolean) primary;
        if (!matches) return false;
        if (rule.darkSensorId() == null || rule.darkSensorId().isBlank()) return true;
        HomeDevice dark = home.devicesById.get(rule.darkSensorId());
        return dark != null && sensorValue(dark, environment.rooms.get(dark.room())) instanceof Boolean darkValue && darkValue;
    }

    private static Object sensorValue(HomeDevice sensor, EnvironmentRoom environment) {
        return switch (sensor.sensor()) {
            case "motion" -> environment.motion; case "dark" -> environment.dark; case "temperature" -> environment.temperature;
            case "door" -> environment.door; case "window" -> environment.window; default -> false;
        };
    }

    private static String scenario(String capability, Environment env, double targetTemperature) {
        EnvironmentRoom room = env.rooms.values().stream().filter(value -> value.motion || value.dark || value.door || value.window || value.temperature != 22)
            .findFirst().orElse(env.rooms.get(ROOMS.getFirst()));
        if ("motion".equals(capability)) return room.motion ? "motion" : "still";
        if ("night".equals(capability)) return room.dark ? room.motion ? "nightMotion" : "nightStill" : room.motion ? "dayMotion" : "day";
        if ("heat".equals(capability)) return room.temperature < targetTemperature ? "cold" : "warm";
        if ("security".equals(capability)) return !room.door ? "doorClosed" : env.security ? "doorArmed" : "doorDisarmed";
        return room.dark ? "dark" : "bright";
    }

    private static boolean sourceSavings(Home home, String type) {
        Map<String, EnvironmentRoom> rooms = defaultRooms(home.targetTemperature - 1);
        for (String room : ROOMS) rooms.put(room, new EnvironmentRoom(true, true, home.targetTemperature - 1, true, true));
        Environment environment = new Environment(rooms, true, "solar".equals(type) ? 1 : 0);
        HomeSimulation baseline = simulate(home.withSourcesDisabled(type), environment);
        HomeSimulation active = simulate("solar".equals(type) ? home.withStorageDisabled() : home, environment);
        return ("solar".equals(type) ? active.solarPower : active.batteryPower) > 0 && active.gridPower < baseline.gridPower;
    }

    private static HomeSimulation simulate(Home home, Environment environment) {
        Map<String, Boolean> onByDevice = new HashMap<>();
        Map<String, List<HomeRule>> rulesByActuator = new HashMap<>();
        for (HomeRule rule : home.rules) rulesByActuator.computeIfAbsent(rule.actuatorId(), ignored -> new ArrayList<>()).add(rule);
        double loadPower = 0;
        double solarPower = 0;
        double batteryPower = 0;
        for (HomeDevice device : home.devices) {
            boolean on = false;
            if (LOADS.contains(device.type())) {
                List<HomeRule> connected = rulesByActuator.getOrDefault(device.id(), List.of()).stream().filter(rule -> home.connectedRules.contains(rule.id())).toList();
                if ("alarm".equals(device.type()) && !environment.security) on = false;
                else on = connected.isEmpty() ? device.enabled() == null ? "light".equals(device.type()) : device.enabled()
                    : connected.stream().anyMatch(rule -> condition(rule, home, environment)
                        && (!"alarm".equals(device.type()) || environment.security));
                if (on) loadPower += LOAD_POWER.get(device.type());
            } else if ("sensor".equals(device.type())) {
                Object value = sensorValue(device, environment.rooms.get(device.room()));
                on = "temperature".equals(device.sensor()) ? (double) value < home.targetTemperature : (boolean) value;
            } else if ("controller".equals(device.type())) {
                on = home.rules.stream().anyMatch(rule -> device.id().equals(rule.controllerId()) && home.connectedRules.contains(rule.id())
                    && condition(rule, home, environment));
            } else if ("solar".equals(device.type())) {
                double power = Boolean.FALSE.equals(device.enabled()) ? 0 : 200 * environment.solar;
                solarPower += power;
                on = power > 0;
            }
            onByDevice.put(device.id(), on);
        }
        double deficit = Math.max(0, loadPower - solarPower);
        for (HomeDevice device : home.devices) {
            if (!"storage".equals(device.type()) || Boolean.FALSE.equals(device.enabled())) continue;
            double power = Math.min(100, deficit);
            batteryPower += power;
            deficit -= power;
            onByDevice.put(device.id(), power > 0);
        }
        return new HomeSimulation(onByDevice, loadPower, solarPower, batteryPower, deficit);
    }

    private static Environment currentEnvironment(Home home) { return new Environment(home.roomEnvironments, home.security, home.solar); }
    private static Map<String, EnvironmentRoom> defaultRooms(double temperature) {
        Map<String, EnvironmentRoom> rooms = new HashMap<>();
        for (String room : ROOMS) rooms.put(room, new EnvironmentRoom(false, false, temperature, false, false));
        return rooms;
    }
    private static HomeDevice findDevice(Home home, String id) { return home.devicesById.get(id); }
    private static EngineFailure failure(String code, Map<String, Object> params) { return new EngineFailure(code, params); }
    private static boolean identifier(String value) { return value != null && IDENTIFIER.matcher(value).matches(); }
    private static boolean bounded(double value, double minimum, double maximum) { return Double.isFinite(value) && value >= minimum && value <= maximum; }
    private static boolean bounded(double value, double maximum) { return Double.isFinite(value) && Math.abs(value) <= maximum; }

    private record EnvironmentRoom(boolean motion, boolean dark, double temperature, boolean door, boolean window) { }
    private record Environment(Map<String, EnvironmentRoom> rooms, boolean security, double solar) { }
    private record HomeSimulation(Map<String, Boolean> onByDevice, double totalPower, double solarPower, double batteryPower, double gridPower) { }
    private record Home(boolean valid, List<EngineFailure> failures, List<HomeDevice> devices, List<HomeConnection> connections,
                        List<HomeRule> rules, Map<String, HomeDevice> devicesById, Set<String> links, Set<String> connectedRules,
                        Map<String, EnvironmentRoom> roomEnvironments, boolean security, double solar, double targetTemperature) {
        private static Home invalid(List<EngineFailure> failures) {
            return new Home(false, failures, List.of(), List.of(), List.of(), Map.of(), Set.of(), Set.of(), defaultRooms(18), true, 0.7, 21);
        }
        private Home withDeviceEnabled(String id, boolean enabled) {
            List<HomeDevice> changed = devices.stream().map(device -> id.equals(device.id())
                ? new HomeDevice(device.id(), device.room(), device.type(), device.sensor(), enabled) : device).toList();
            return new Home(valid, failures, changed, connections, rules, indexDevices(changed), links, connectedRules, roomEnvironments, security, solar, targetTemperature);
        }
        private Home withSourcesDisabled(String type) {
            List<HomeDevice> changed = devices.stream().map(device -> type.equals(device.type()) || "storage".equals(device.type())
                ? new HomeDevice(device.id(), device.room(), device.type(), device.sensor(), false) : device).toList();
            return new Home(valid, failures, changed, connections, rules, indexDevices(changed), links, connectedRules, roomEnvironments, security, solar, targetTemperature);
        }
        private Home withStorageDisabled() {
            List<HomeDevice> changed = devices.stream().map(device -> "storage".equals(device.type())
                ? new HomeDevice(device.id(), device.room(), device.type(), device.sensor(), false) : device).toList();
            return new Home(valid, failures, changed, connections, rules, indexDevices(changed), links, connectedRules, roomEnvironments, security, solar, targetTemperature);
        }
        private static Map<String, HomeDevice> indexDevices(List<HomeDevice> devices) {
            Map<String, HomeDevice> result = new HashMap<>();
            for (HomeDevice device : devices) result.put(device.id(), device);
            return Map.copyOf(result);
        }
    }
}