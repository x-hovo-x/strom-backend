package com.asa.strom.repository;

import com.asa.strom.model.LevelProgress;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface LevelProgressRepository extends MongoRepository<LevelProgress, String> {

    List<LevelProgress> findByUserIdOrderByLevelIdAsc(String userId);
    Optional<LevelProgress> findByUserIdAndLevelId(String userId, int levelId);
}
