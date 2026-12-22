package com.asa.strom.game.domain;

import java.util.Map;

public record HomeEnvironment(Map<String, HomeRoomEnvironment> rooms, Boolean security, Double solar,
                              Boolean motion, Boolean dark, Double temperature, Boolean door, Boolean window) {
}