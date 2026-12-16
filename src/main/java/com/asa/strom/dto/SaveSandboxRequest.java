package com.asa.strom.dto;

import com.asa.strom.model.BoardModule;
import com.asa.strom.model.BoardWire;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record SaveSandboxRequest(
    String id,

    @NotBlank(message = "Board title is required")
    @Size(max = 64, message = "Title must be at most 64 characters")
    String title,

    @NotNull(message = "Modules list is required")
    List<BoardModule> modules,

    @NotNull(message = "Wires list is required")
    List<BoardWire> wires
) {}