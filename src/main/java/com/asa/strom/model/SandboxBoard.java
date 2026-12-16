package com.asa.strom.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "sandbox_boards")
public class SandboxBoard {

    @Id
    private String id;

    @Indexed
    private String userId;

    private String title;
    private List<BoardModule> modules = new ArrayList<>();
    private List<BoardWire> wires = new ArrayList<>();
    private Instant updatedAt = Instant.now();

    public SandboxBoard() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public List<BoardModule> getModules() { return modules; }
    public void setModules(List<BoardModule> modules) { this.modules = modules; }

    public List<BoardWire> getWires() { return wires; }
    public void setWires(List<BoardWire> wires) { this.wires = wires; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}