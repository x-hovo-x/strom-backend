package com.asa.strom.game.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SimulationResult(Boolean ok, SimulationFault fault, List<SimulationWarning> warnings,
                               Map<String, ComponentMeasurement> components, Map<String, Double> nodes,
                               Double sourceCurrent, Double totalPower, Double equivalentResistance) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationFault(String code, String componentId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationWarning(String code, String componentId, Map<String, Object> params) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ComponentMeasurement(Double voltage, Double current, Double power, Boolean lit, Boolean tripped,
                                       Map<String, Double> terminalCurrents, String meterMode, Double meterRange,
                                       Double meterReading, Boolean overrange, Boolean on) {
    }
}