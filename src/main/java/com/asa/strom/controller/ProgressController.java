package com.asa.strom.controller;

import com.asa.strom.dto.ProgressDto;
import com.asa.strom.dto.SaveProgressRequest;
import com.asa.strom.dto.SyncProgressItem;
import com.asa.strom.model.LevelProgress;
import com.asa.strom.repository.LevelProgressRepository;
import com.asa.strom.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/progress")
public class ProgressController {

    private final LevelProgressRepository progressRepository;

    public ProgressController(LevelProgressRepository progressRepository) {
        this.progressRepository = progressRepository;
    }

    @GetMapping
    public List<ProgressDto> getAllProgress(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return progressRepository.findByUserIdOrderByLevelIdAsc(currentUser.userId())
            .stream()
            .map(ProgressDto::from)
            .toList();
    }

    @PostMapping("/{levelId}")
    public ProgressDto saveLevelProgress(
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        @PathVariable int levelId,
        @Valid @RequestBody SaveProgressRequest request
    ) {
        if (levelId < 1 || levelId > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid levelId");
        }

        LevelProgress saved = upsertProgress(
            currentUser.userId(),
            levelId,
            request.completed(),
            request.stars(),
            request.timeSec()
        );
        return ProgressDto.from(saved);
    }

    @PostMapping("/sync")
    public List<ProgressDto> syncOfflineProgress(
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        @Valid @RequestBody List<SyncProgressItem> items
    ) {
        for (SyncProgressItem item : items) {
            upsertProgress(
                currentUser.userId(),
                item.levelId(),
                item.completed(),
                item.stars(),
                item.bestTimeSec()
            );
        }
        return getAllProgress(currentUser);
    }

    private LevelProgress upsertProgress(
        String userId,
        int levelId,
        boolean completed,
        int stars,
        Integer timeSec
    ) {
        LevelProgress entity = progressRepository.findByUserIdAndLevelId(userId, levelId)
            .orElseGet(() -> {
                LevelProgress fresh = new LevelProgress();
                fresh.setUserId(userId);
                fresh.setLevelId(levelId);
                return fresh;
            });

        entity.setCompleted(entity.isCompleted() || completed);
        entity.setStars(Math.max(entity.getStars(), stars));

        if (timeSec != null) {
            Integer prevBest = entity.getBestTimeSec();
            entity.setBestTimeSec(prevBest == null ? timeSec : Math.min(prevBest, timeSec));
        }

        entity.setUpdatedAt(Instant.now());
        return progressRepository.save(entity);
    }
}