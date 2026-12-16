package com.asa.strom.repository;

import com.asa.strom.model.SandboxBoard;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SandboxBoardRepository extends MongoRepository<SandboxBoard, String> {

    List<SandboxBoard> findByUserIdOrderByUpdatedAtDesc(String userId);
    Optional<SandboxBoard> findByIdAndUserId(String id, String userId);
}