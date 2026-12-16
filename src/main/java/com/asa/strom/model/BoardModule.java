package com.asa.strom.model;

public record BoardModule(
    String id,
    String type,
    int slot,
    String label,
    Integer ratingAmps
) {}