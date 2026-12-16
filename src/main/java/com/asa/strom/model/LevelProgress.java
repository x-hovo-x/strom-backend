package com.asa.strom.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document(collection = "level_progress")
@CompoundIndex(name = "user_level_idx", def = "{'userId': 1, 'levelId': 1}", unique = true)
public class LevelProgress {

    @Id
    private String id;

    private String userId;
    private int levelId;
    private boolean completed;
    private int stars;
    private Integer bestTimeSec;
    private Instant updatedAt = Instant.now();

    public LevelProgress() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public int getLevelId() { return levelId; }
    public void setLevelId(int levelId) { this.levelId = levelId; }

    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }

    public int getStars() { return stars; }
    public void setStars(int stars) { this.stars = stars; }

    public Integer getBestTimeSec() { return bestTimeSec; }
    public void setBestTimeSec(Integer bestTimeSec) { this.bestTimeSec = bestTimeSec; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}