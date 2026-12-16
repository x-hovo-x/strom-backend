package com.asa.strom.dto;

import com.asa.strom.model.BoardModule;
import com.asa.strom.model.BoardWire;
import com.asa.strom.model.SandboxBoard;

import java.time.Instant;
import java.util.List;

public record SandboxBoardDto(
    String id,
    String title,
    List<BoardModule> modules,
    List<BoardWire> wires,
    Instant updatedAt
) {
    public static SandboxBoardDto from(SandboxBoard entity) {
        return new SandboxBoardDto(
            entity.getId(),
            entity.getTitle(),
            entity.getModules(),
            entity.getWires(),
            entity.getUpdatedAt()
        );
    }
}