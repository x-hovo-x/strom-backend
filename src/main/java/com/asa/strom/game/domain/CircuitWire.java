package com.asa.strom.game.domain;

import java.util.List;

public record CircuitWire(String id, String from, String to, List<RoutePoint> points) {
    public CircuitWire(String id, String from, String to) {
        this(id, from, to, null);
    }

    public record RoutePoint(Double x, Double y) {
    }
}