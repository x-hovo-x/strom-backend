package com.asa.strom.game.domain;

import java.util.List;

public record HomeDesign(Integer version, List<HomeDevice> devices, List<HomeConnection> connections,
                         List<HomeRule> rules, HomeEnvironment environment, Double targetTemperature) {
}