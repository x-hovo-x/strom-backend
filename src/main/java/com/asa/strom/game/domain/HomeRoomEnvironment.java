package com.asa.strom.game.domain;

public record HomeRoomEnvironment(Boolean motion, Boolean dark, Double temperature,
                                  Boolean door, Boolean window) {
}