package com.asa.strom.controller;

import com.asa.strom.dto.SandboxBoardDto;
import com.asa.strom.dto.SaveSandboxRequest;
import com.asa.strom.model.SandboxBoard;
import com.asa.strom.repository.SandboxBoardRepository;
import com.asa.strom.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/sandbox")
public class SandboxController {

    private static final int MAX_BOARDS_PER_USER = 25;

    private final SandboxBoardRepository sandboxRepository;

    public SandboxController(SandboxBoardRepository sandboxRepository) {
        this.sandboxRepository = sandboxRepository;
    }

    @GetMapping
    public List<SandboxBoardDto> listBoards(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return sandboxRepository.findByUserIdOrderByUpdatedAtDesc(currentUser.userId())
            .stream()
            .map(SandboxBoardDto::from)
            .toList();
    }

    @PostMapping
    public SandboxBoardDto saveBoard(
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        @Valid @RequestBody SaveSandboxRequest request
    ) {
        String userId = currentUser.userId();
        SandboxBoard board;

        if (request.id() != null && !request.id().isBlank()) {
            board = sandboxRepository.findByIdAndUserId(request.id(), userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        } else {
            if (sandboxRepository.findByUserIdOrderByUpdatedAtDesc(userId).size() >= MAX_BOARDS_PER_USER) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Maximum saved boards limit reached");
            }
            board = new SandboxBoard();
            board.setUserId(userId);
        }

        board.setTitle(request.title().trim());
        board.setModules(request.modules());
        board.setWires(request.wires());
        board.setUpdatedAt(Instant.now());

        return SandboxBoardDto.from(sandboxRepository.save(board));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBoard(
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        @PathVariable String id
    ) {
        SandboxBoard board = sandboxRepository.findByIdAndUserId(id, currentUser.userId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        sandboxRepository.delete(board);
    }
}