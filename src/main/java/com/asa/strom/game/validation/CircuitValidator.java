package com.asa.strom.game.validation;

import com.asa.strom.game.domain.*;

import java.util.*;
import java.util.regex.Pattern;

public final class CircuitValidator {
    private static final int MAX_WIRE_POINTS = 32;
    private static final double MAX_WIRE_COORDINATE = 9000;
    private static final Pattern IDENTIFIER = Pattern.compile("[\\w-]{1,80}");
    private static final Set<String> POSITIVE_PARAMETERS = Set.of("voltage", "resistance", "forwardVoltage", "maxCurrent",
        "onResistance", "rating", "pickupVoltage", "thresholdVoltage", "range", "inputResistance", "shuntResistance");

    public boolean isValid(Circuit circuit, List<CatalogComponent> catalog) {
        if (circuit == null || circuit.components() == null || circuit.wires() == null
            || circuit.components().size() > 150 || circuit.wires().size() > 400 || catalog == null) return false;
        Map<String, CatalogComponent> definitions = new HashMap<>();
        for (CatalogComponent item : catalog) definitions.put(item.type(), item);
        Set<String> componentIds = new HashSet<>();
        Set<String> terminals = new HashSet<>();
        for (CircuitComponent component : circuit.components()) {
            if (component == null || !identifier(component.id()) || !componentIds.add(component.id())) return false;
            CatalogComponent definition = definitions.get(component.type());
            if (definition == null || definition.terminals() == null) return false;
            if (!bounded(component.x(), 10000) || !bounded(component.y(), 10000)
                || (component.rotation() != null && !Double.isFinite(component.rotation()))) return false;
            Map<String, Object> parameters = component.params() == null ? Map.of() : component.params();
            for (Map.Entry<String, Object> parameter : parameters.entrySet()) {
                Object value = parameter.getValue();
                if (value instanceof Number number) {
                    if (!Double.isFinite(number.doubleValue())) return false;
                } else if (value instanceof Boolean) {
                    continue;
                } else if (value instanceof String text && "multimeter".equals(component.type())
                    && "mode".equals(parameter.getKey()) && Set.of("voltage", "current").contains(text)) {
                    continue;
                } else return false;
            }
            for (String name : POSITIVE_PARAMETERS) {
                Object value = parameters.get(name);
                if (value != null && (!(value instanceof Number number) || number.doubleValue() <= 0)) return false;
            }
            Object light = parameters.get("light");
            if (light != null && (!(light instanceof Number number) || number.doubleValue() < 0 || number.doubleValue() > 1)) return false;
            Object temperature = parameters.get("temperature");
            if (temperature != null && (!(temperature instanceof Number number) || number.doubleValue() <= -273.15)) return false;
            Object closed = parameters.get("closed");
            if (closed != null && !(closed instanceof Boolean)) return false;
            if ("multimeter".equals(component.type())) {
                Object mode = parameters.getOrDefault("mode", "voltage");
                if (!(mode instanceof String text) || !Set.of("voltage", "current").contains(text)) return false;
            }
            for (String terminal : definition.terminals()) terminals.add(component.id() + ":" + terminal);
        }
        Set<String> wireIds = new HashSet<>();
        for (CircuitWire wire : circuit.wires()) {
            if (wire == null || !identifier(wire.id()) || !wireIds.add(wire.id())
                || !terminals.contains(wire.from()) || !terminals.contains(wire.to()) || wire.from().equals(wire.to())) return false;
            if (wire.points() != null) {
                if (wire.points().size() > MAX_WIRE_POINTS) return false;
                for (CircuitWire.RoutePoint point : wire.points()) {
                    if (point == null || !bounded(point.x(), MAX_WIRE_COORDINATE) || !bounded(point.y(), MAX_WIRE_COORDINATE)
                        || point.x() == null || point.y() == null) return false;
                }
            }
        }
        if (circuit.home() != null && !validHomeShape(circuit.home())) return false;
        return true;
    }

    public boolean isAvailable(CampaignLevel level, Circuit circuit) {
        return level == null || level.availableComponents() == null
            || circuit.components().stream().allMatch(component -> level.availableComponents().contains(component.type()));
    }

    private static boolean validHomeShape(com.asa.strom.game.domain.HomeDesign home) {
        return (home.devices() == null || home.devices().size() <= 128)
            && (home.connections() == null || home.connections().size() <= 256)
            && (home.rules() == null || home.rules().size() <= 256);
    }

    private static boolean identifier(String value) {
        return value != null && IDENTIFIER.matcher(value).matches();
    }

    private static boolean bounded(Double value, double maximum) {
        return value == null || (Double.isFinite(value) && Math.abs(value) <= maximum);
    }
}