package com.asa.strom.model;

public record BoardWire(
    String id,
    String fromTerminal,
    String toTerminal,
    String color
) {}