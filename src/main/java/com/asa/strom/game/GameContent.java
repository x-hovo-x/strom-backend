package com.asa.strom.game;

import com.asa.strom.game.domain.CampaignLevel;
import com.asa.strom.game.domain.CatalogComponent;
import com.asa.strom.game.domain.LocalizedText;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GameContent implements ApplicationRunner {

    private final MongoTemplate mongo;
    private final GameEngine engine;
    private static final Set<String> UPDATED_UNLOCKS = Set.of(
        "diode", "led", "ldr", "ntc", "transistor", "relay", "motion", "coil", "motor",
        "generator", "solar", "storage", "capacitor", "transformer", "heater", "alarm", "blinds"
    );
    private static final Set<String> LEVEL_FIELDS = Set.of("_id", "id", "chapterId", "kind", "difficulty", "xpReward",
        "prerequisites", "title", "description", "instructions", "objectives", "hints", "requiredComponents",
        "availableComponents", "starter", "validationRules", "curriculumBand", "curriculumTopics",
        "curriculumReferences", "calculation");

    public GameContent(MongoTemplate mongo, GameEngine engine) {
        this.mongo = mongo;
        this.engine = engine;
    }

    @Override
    public void run(ApplicationArguments args) {
        seedLevels();
        List<CatalogComponent> components = engine.catalog();
        seed("game_components", components);
        synchronizeComponentUnlocks(components);
    }

    private void seedLevels() {
        List<CampaignLevel> entries = engine.campaign().levels();
        List<CampaignLevel> previousEntries = engine.previousCampaign().levels();
        Map<String, List<LocalizedText>> previousHintArrays = engine.previousHints().previousHints();
        List<CampaignLevel> previousReviewEntries = engine.previousContentReview().levels();
        for (CampaignLevel entry : entries) {
            Integer id = entry.id();
            CampaignLevel existing = mongo.findById(id, CampaignLevel.class, "game_levels");
            if (existing == null) {
                mongo.insert(entry, "game_levels");
                continue;
            }
            if (!hasOnlyKnownLevelFields(id)) continue;
            CampaignLevel previous = previousEntries.stream()
                .filter(item -> id.equals(item.id()))
                .findFirst().orElse(null);
            List<LocalizedText> oldHints = previousHintArrays == null
                ? null : previousHintArrays.get(String.valueOf(id));
            if (previous != null && oldHints != null && unchangedExceptHints(existing, previous)
                && oldHints.equals(existing.hints())) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("hints").is(oldHints)),
                    new Update().set("hints", entry.hints()), "game_levels");
                existing = existing.withHints(entry.hints());
            }
            CampaignLevel previousReview = previousReviewEntries.stream()
                .filter(item -> id.equals(item.id()))
                .findFirst().orElse(null);
            if (previousReview != null && existing.equals(previousReview)) {
                mongo.save(entry, "game_levels");
                continue;
            }
            if (previous != null && existing.equals(previous)) {
                mongo.save(entry, "game_levels");
            }
        }
    }

    private static boolean unchangedExceptHints(CampaignLevel existing, CampaignLevel previous) {
        return existing.equals(previous.withHints(existing.hints()));
    }

    private boolean hasOnlyKnownLevelFields(Integer id) {
        Aggregation aggregation = Aggregation.newAggregation(
            Aggregation.match(Criteria.where("_id").is(id)),
            Aggregation.stage("{ $project: { fields: { $map: { input: { $objectToArray: '$$ROOT' }, "
                + "as: 'field', in: '$$field.k' } } } }")
        );
        LevelFields fields = mongo.aggregate(aggregation, "game_levels", LevelFields.class).getUniqueMappedResult();
        return fields != null && fields.fields() != null && LEVEL_FIELDS.containsAll(fields.fields());
    }

    private record LevelFields(List<String> fields) {
    }

    private void synchronizeComponentUnlocks(List<CatalogComponent> components) {
        for (CatalogComponent component : components) {
            String type = component.type();
            Integer unlockLevel = component.unlockLevel();
            if (UPDATED_UNLOCKS.contains(type) && unlockLevel != null) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(type)),
                    new Update().set("unlockLevel", unlockLevel), "game_components");
            }
        }
    }

    private void seed(String collection, List<CatalogComponent> entries) {
        for (CatalogComponent entry : entries) {
            if (mongo.findById(entry.type(), CatalogComponent.class, collection) == null) {
                mongo.insert(entry, collection);
            }
        }
    }

    public List<CampaignLevel> levels() {
        return mongo.find(new Query().with(Sort.by("_id")), CampaignLevel.class, "game_levels");
    }

    public List<CatalogComponent> components() {
        return mongo.findAll(CatalogComponent.class, "game_components");
    }

    public CampaignLevel level(int id) {
        if (id < 1 || id > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid levelId");
        CampaignLevel level = mongo.findById(id, CampaignLevel.class, "game_levels");
        if (level == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Level not found");
        return level;
    }
}