package com.asa.strom.game.domain;

import java.util.List;

public record Circuit(List<CircuitComponent> components, List<CircuitWire> wires, HomeDesign home) {
}