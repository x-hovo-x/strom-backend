package com.asa.strom.game.domain;

public record HomeRule(String id, String room, String sensor, String action, Boolean andDark,
                       String sensorId, String darkSensorId, String controllerId, String actuatorId,
                       Double threshold) {
}