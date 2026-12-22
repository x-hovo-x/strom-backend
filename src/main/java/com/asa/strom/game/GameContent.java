package com.asa.strom.game;

import com.asa.strom.game.domain.CatalogComponent;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

@Component
public class GameContent implements ApplicationRunner {

    private final MongoTemplate mongo;
    private final GameEngine engine;
    private final CampaignPublicationService campaign;
    private static final Set<String> UPDATED_UNLOCKS = Set.of(
        "diode", "led", "ldr", "ntc", "transistor", "relay", "motion", "coil", "motor",
        "generator", "solar", "storage", "capacitor", "transformer", "heater", "alarm", "blinds"
    );
    public GameContent(MongoTemplate mongo, GameEngine engine, CampaignPublicationService campaign) {
        this.mongo = mongo;
        this.engine = engine;
        this.campaign = campaign;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<CatalogComponent> components = engine.catalog();
        seed("game_components", components);
        synchronizeComponentUnlocks(components);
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

    public List<com.asa.strom.game.domain.CampaignLevel> levels() { return campaign.levels(); }

    public List<CatalogComponent> components() {
        return mongo.findAll(CatalogComponent.class, "game_components");
    }

    public com.asa.strom.game.domain.CampaignLevel level(int id) { return campaign.level(id); }
}