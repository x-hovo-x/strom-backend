package com.asa.strom.game.domain;

public record Calculation(String quantity, LocalizedText prompt, Double answer, Double tolerance, String unit) {
}