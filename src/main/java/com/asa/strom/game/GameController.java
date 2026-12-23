package com.asa.strom.game;

import com.asa.strom.game.domain.*;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignContentResponse;
import com.asa.strom.game.dto.GameDtos.*;
import com.asa.strom.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.BasicUpdate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/game")
public class GameController {

    private final MongoTemplate mongo;
    private final GameContent content;
    private final CampaignPublicationService publication;
    private final GameEngine engine;
    private final JsonMapper objectMapper;

    public GameController(MongoTemplate mongo, GameContent content, CampaignPublicationService publication,
                          GameEngine engine, JsonMapper objectMapper) {
        this.mongo = mongo;
        this.content = content;
        this.publication = publication;
        this.engine = engine;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/campaign")
    public List<LevelResponse> campaign() {
        return content.levels().stream().map(LevelResponse::from).toList();
    }

    @GetMapping("/content")
    public CampaignContentResponse campaignContent() {
        com.asa.strom.game.domain.CampaignPublication current = publication.current();
        if (current == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "CAMPAIGN_NOT_PUBLISHED");
        }
        return CampaignContentResponse.from(current);
    }

    @GetMapping("/campaign/{id}")
    public LevelResponse level(@PathVariable int id) {
        return LevelResponse.from(content.level(id));
    }

    @GetMapping("/components")
    public List<ComponentResponse> components() {
        return content.components().stream().map(ComponentResponse::from).toList();
    }

    @GetMapping("/settings")
    public SettingsResponse settings(@AuthenticationPrincipal AuthenticatedUser user) {
        GameSettings settings = mongo.findById(user.userId(), GameSettings.class, "game_settings");
        String language = settings == null ? "de" : settings.language();
        return new SettingsResponse(language != null && List.of("de", "en", "ru").contains(language) ? language : "de");
    }

    @PutMapping("/settings")
    public SettingsResponse settings(@AuthenticationPrincipal AuthenticatedUser user,
                                     @Valid @RequestBody GameRequests.Settings request) {
        mongo.upsert(Query.query(Criteria.where("_id").is(user.userId())),
            new Update().set("language", request.language()).set("updatedAt", Instant.now().toString()), "game_settings");
        return new SettingsResponse(request.language());
    }

    @GetMapping("/progress")
    public List<ProgressResponse> progress(@AuthenticationPrincipal AuthenticatedUser user) {
        return mongo.find(owner(user).with(Sort.by("levelId")), GameProgress.class, "game_progress").stream()
            .map(GameController::progressResponse).toList();
    }

    @PostMapping("/validate")
    public EngineEvaluationResult validate(@AuthenticationPrincipal AuthenticatedUser user,
                                           @Valid @RequestBody GameRequests.Validate request) {
        checkCircuit(request.circuit(), request.home());
        if (request.calculationAnswer() != null && !Double.isFinite(request.calculationAnswer())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid calculation answer");
        }
        CampaignLevel level = content.level(request.levelId());
        if (level.id() > 5 && user == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "REGISTRATION_REQUIRED");
        }
        EngineEvaluationResult evaluation;
        if (level.activities() != null) {
            if (request.activityType() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ACTIVITY_REQUIRED");
            if ("complete".equals(request.activityType())) {
                if (request.activities() != null) {
                    for (GameRequests.ActivityEvidence activity : request.activities()) {
                        if (activity == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid activity evidence");
                        if (activity.solution() != null) checkCircuit(activity.solution(), activity.solution().home());
                        if (activity.challenge() != null) checkCircuit(activity.challenge(), activity.challenge().home());
                    }
                }
                evaluation = engine.evaluateActivities(level, request.activities(), request.hintsUsed());
                if (Boolean.TRUE.equals(evaluation.invalid())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid activity circuit");
                return evaluation;
            }
            if ("repair".equals(request.activityType())) {
                checkCircuit(request.challenge(), request.challenge() == null ? null : request.challenge().home());
                checkCircuit(request.baseline(), request.baseline() == null ? null : request.baseline().home());
            }
            if (request.activityAnswer() != null && !Double.isFinite(request.activityAnswer())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid activity answer");
            }
            evaluation = engine.evaluateActivity(level, request.activityType(), request.circuit(), request.challenge(),
                request.baseline(), request.hintsUsed(), request.activityAnswer());
        } else {
            evaluation = engine.evaluate(new EngineEvaluationRequest(level, request.circuit(), request.home(),
                request.hintsUsed(), request.calculationAnswer(), false));
        }
        if (Boolean.TRUE.equals(evaluation.invalid())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid circuit");
        }
        return evaluation;
    }

    @PostMapping("/results")
    public ResultResponse result(@AuthenticationPrincipal AuthenticatedUser user,
                                 @Valid @RequestBody GameRequests.Result request) {
        checkCircuit(request.circuit(), request.home());
        if (request.calculationAnswer() != null && !Double.isFinite(request.calculationAnswer())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid calculation answer");
        }
        CampaignLevel level = content.level(request.levelId());
        for (Integer prerequisite : level.prerequisites() == null ? List.<Integer>of() : level.prerequisites()) {
            if (!mongo.exists(owner(user).addCriteria(Criteria.where("levelId").is(prerequisite)
                .and("completed").is(true)), "game_progress")) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Complete prerequisite levels first");
            }
        }
        EngineEvaluationResult evaluation;
        if (level.activities() != null) {
            if (request.activities() == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "ACTIVITIES_REQUIRED");
            for (GameRequests.ActivityEvidence activity : request.activities()) {
                if (activity == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid activity evidence");
                if (activity.solution() != null) checkCircuit(activity.solution(), activity.solution().home());
                if (activity.challenge() != null) checkCircuit(activity.challenge(), activity.challenge().home());
                if (activity.answer() != null && !Double.isFinite(activity.answer())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid activity answer");
                }
            }
            evaluation = engine.evaluateActivities(level, request.activities(), request.hintsUsed());
        } else {
            if (request.activities() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ACTIVITIES_UNSUPPORTED");
            evaluation = engine.evaluate(new EngineEvaluationRequest(level, request.circuit(), request.home(),
                request.hintsUsed(), request.calculationAnswer(), false));
        }
        if (Boolean.TRUE.equals(evaluation.invalid())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid circuit");
        }
        boolean complete = Boolean.TRUE.equals(evaluation.complete());
        String now = Instant.now().toString();
        String submissionId = request.submissionId() == null ? UUID.randomUUID().toString() : request.submissionId();
        String progressId = user.userId() + ":" + request.levelId();
        mongo.upsert(Query.query(Criteria.where("_id").is(progressId)), new Update()
            .setOnInsert("userId", user.userId()).setOnInsert("levelId", request.levelId())
            .setOnInsert("completed", false).setOnInsert("stars", 0).setOnInsert("xp", 0)
            .setOnInsert("attempts", 0).setOnInsert("totalHintsUsed", 0).setOnInsert("totalHintsKnown", true)
            .setOnInsert("bestHintsKnown", false), "game_progress");
        EngineScore score = complete ? evaluation.score() : null;
        List<String> failureCodes = evaluation.failures() == null ? List.of() : evaluation.failures().stream().map(item -> item.code())
            .filter(code -> code != null && !code.isBlank()).distinct().limit(8).toList();
        GameAttempt attempt = new GameAttempt(submissionId, complete,
            complete ? score.stars() : 0, complete ? score.xp() : 0,
            complete && Boolean.TRUE.equals(score.efficient()), request.hintsUsed(), request.timeSec(), now,
            complete ? List.of() : failureCodes);
        Map<String, Object> set = new java.util.HashMap<>();
        set.put("updatedAt", now);
        Map<String, Object> increments = Map.of("attempts", 1, "totalHintsUsed", request.hintsUsed());
        Map<String, Object> pushes = new java.util.HashMap<>();
        pushes.put("recentAttempts", Map.of("$each", List.of(attempt), "$slice", -30));
        pushes.put("processedSubmissionIds", Map.of("$each", List.of(submissionId), "$slice", -200));
        if (complete) {
            set.put("completed", true);
            set.put("bestHintsKnown", true);
            set.put("hintsUsed", request.hintsUsed());
        }
        Map<String, Object> operators = new java.util.HashMap<>();
        operators.put("$set", set);
        operators.put("$inc", increments);
        operators.put("$push", pushes);
        if (complete) {
            operators.put("$max", Map.of("stars", score.stars(), "xp", score.xp()));
            operators.put("$min", Map.of("bestHintsUsed", request.hintsUsed(), "bestTimeSec", request.timeSec()));
        }
        Query newSubmission = Query.query(Criteria.where("_id").is(progressId)
            .and("processedSubmissionIds").ne(submissionId));
        mongo.updateFirst(newSubmission, new BasicUpdate(serializedJson(operators)), "game_progress");
        GameProgress progress = mongo.findById(progressId, GameProgress.class, "game_progress");
        if (progress == null) throw new IllegalStateException("Game progress could not be saved");
        if (complete && progress.completedAt() == null) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(progressId).and("completedAt").exists(false)),
                new Update().set("completedAt", now), "game_progress");
            progress = mongo.findById(progressId, GameProgress.class, "game_progress");
        }
        return resultResponse(progress, complete, attempt);
    }

    @GetMapping("/circuits")
    public List<SavedCircuitResponse> circuits(@AuthenticationPrincipal AuthenticatedUser user) {
        return mongo.find(owner(user).with(Sort.by(Sort.Direction.DESC, "updatedAt")).limit(25),
            SavedCircuit.class, "game_circuits").stream().map(GameController::circuitResponse).toList();
    }

    @PostMapping("/circuits")
    public SavedCircuitResponse saveCircuit(@AuthenticationPrincipal AuthenticatedUser user,
                                            @Valid @RequestBody GameRequests.SaveCircuit request) {
        checkCircuit(request.circuit(), request.home());
        String mode = request.mode() != null ? request.mode()
            : request.home() != null || (request.levelId() != null && request.levelId() >= 91) ? "home" : "circuit";
        if (request.levelId() != null) {
            CampaignLevel level = content.level(request.levelId());
            if ("home".equals(level.kind()) != "home".equals(mode)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Workspace mode does not match the level");
            }
        }
        EngineEvaluationResult validation = engine.evaluate(new EngineEvaluationRequest(null, request.circuit(),
            request.home(), 0, null, true));
        if (Boolean.TRUE.equals(validation.invalid())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid circuit");
        }
        String id = request.id();
        if (id == null || id.isBlank()) {
            id = request.clientId() == null ? UUID.randomUUID().toString()
                : UUID.nameUUIDFromBytes((user.userId() + ":" + request.clientId()).getBytes(StandardCharsets.UTF_8)).toString();
            if (!mongo.exists(owner(user).addCriteria(Criteria.where("_id").is(id)), "game_circuits")
                && mongo.count(owner(user), "game_circuits") >= 25) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Maximum of 25 saved circuits reached");
            }
        } else {
            requireCircuit(user, id);
        }
        Update update = new Update().set("userId", user.userId()).set("title", request.title().trim())
            .setOnInsert("createdAt", Instant.now().toString())
            .set("mode", mode)
            .set("levelId", request.levelId()).set("circuit", request.circuit())
            .set("home", request.home())
            .set("updatedAt", Instant.now().toString());
        if (request.clientId() != null) update.set("clientId", request.clientId());
        SavedCircuit saved = mongo.findAndModify(owner(user).addCriteria(Criteria.where("_id").is(id)), update,
            FindAndModifyOptions.options().upsert(true).returnNew(true), SavedCircuit.class, "game_circuits");
        return circuitResponse(saved);
    }

    @DeleteMapping("/circuits/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCircuit(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id) {
        if (id.startsWith("local_") && id.length() <= 80) {
            id = UUID.nameUUIDFromBytes((user.userId() + ":" + id).getBytes(StandardCharsets.UTF_8)).toString();
        }
        requireCircuit(user, id);
        mongo.remove(owner(user).addCriteria(Criteria.where("_id").is(id)), "game_circuits");
    }

    private void requireCircuit(AuthenticatedUser user, String id) {
        if (id.length() > 80 || !mongo.exists(owner(user).addCriteria(Criteria.where("_id").is(id)), "game_circuits")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Circuit not found");
        }
    }

    private static Query owner(AuthenticatedUser user) {
        return Query.query(Criteria.where("userId").is(user.userId()));
    }

    private static SavedCircuitResponse circuitResponse(SavedCircuit circuit) {
        return new SavedCircuitResponse(circuit.id(), circuit.clientId(), circuit.title(), circuit.mode(),
            circuit.levelId(), circuit.circuit(), circuit.home(), circuit.createdAt(), circuit.updatedAt());
    }

    private void checkCircuit(Circuit circuit, HomeDesign home) {
        if (circuit == null || circuit.components() == null || circuit.components().size() > 150
            || circuit.wires() == null || circuit.wires().size() > 400) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Circuit limit is 150 components and 400 wires");
        }
        HomeDesign effectiveHome = home != null ? home : circuit.home();
        checkValue(objectMapper.convertValue(circuit, new TypeReference<Map<String, Object>>() {}), 0);
        if (effectiveHome != null) checkValue(objectMapper.convertValue(effectiveHome, new TypeReference<Map<String, Object>>() {}), 0);
        if (serializedSize(circuit) > 262144 || (effectiveHome != null && serializedSize(effectiveHome) > 131072)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Circuit payload is too large");
        }
    }

    private int serializedSize(Object value) {
        try {
            return objectMapper.writeValueAsBytes(value).length;
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid circuit payload");
        }
    }

    private String serializedJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid update payload");
        }
    }

    private static ProgressResponse progressResponse(GameProgress progress) {
        return new ProgressResponse(progress.levelId(), progress.completed(), progress.stars(), progress.xp(),
            progress.attempts(), progress.totalHintsUsed(), progress.totalHintsKnown(), progress.bestHintsKnown(),
            progress.hintsUsed(), progress.bestHintsUsed(), progress.bestTimeSec(), progress.completedAt(),
            progress.updatedAt(), progress.recentAttempts());
    }

    private static ResultResponse resultResponse(GameProgress progress, boolean valid, GameAttempt attempt) {
        return new ResultResponse(progress.levelId(), progress.completed(), progress.stars(), progress.xp(),
            progress.attempts(), progress.totalHintsUsed(), progress.totalHintsKnown(), progress.bestHintsKnown(),
            progress.hintsUsed(), progress.bestHintsUsed(), progress.bestTimeSec(), progress.completedAt(),
            progress.updatedAt(), progress.recentAttempts(), valid, attempt);
    }

    private static void checkValue(Object value, int depth) {
        if (depth > 12) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Circuit nesting is too deep");
        if (value instanceof Map<?, ?> map) {
            if (map.size() > 64) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Too many object fields");
            map.forEach((key, entry) -> {
                if (!(key instanceof String field) || field.length() > 80 || field.startsWith("$") || field.contains(".")) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid field name");
                }
                checkValue(entry, depth + 1);
            });
        } else if (value instanceof List<?> list) {
            if (list.size() > 400) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Too many entries");
            list.forEach(entry -> checkValue(entry, depth + 1));
        } else if (value instanceof String text && text.length() > 512) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Circuit text is too long");
        } else if (value instanceof Number number && !Double.isFinite(number.doubleValue())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Circuit numbers must be finite");
        }
    }
}