package com.asa.strom.game;

import com.asa.strom.game.domain.*;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignPreviewRequest;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignPreviewResponse;
import com.asa.strom.game.dto.CampaignPublicationDtos.PublishCampaignRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@Service
public class CampaignPublicationService {
    private static final String ACTIVE_ID = "active";

    private final MongoTemplate mongo;
    private final GameEngine engine;
    private final CampaignContentValidator validator;

    public CampaignPublicationService(MongoTemplate mongo, GameEngine engine, CampaignContentValidator validator) {
        this.mongo = mongo;
        this.engine = engine;
        this.validator = validator;
    }

    public CampaignPublication current() {
        return mongo.findById(ACTIVE_ID, CampaignPublication.class);
    }

    public CampaignContent publishedContent() {
        CampaignPublication publication = current();
        if (publication == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "CAMPAIGN_NOT_PUBLISHED");
        }
        return publication.content();
    }

    public List<CampaignLevel> levels() {
        return publishedContent().levels();
    }

    public CampaignLevel level(int id) {
        if (id < 1 || id > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid levelId");
        return levels().stream().filter(level -> level.id() == id).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Level not found"));
    }

    public CampaignPublication publish(PublishCampaignRequest request, String administrator) {
        if (request == null || request.expectedRevision() < 0 || request.expectedRevision() > 1_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid expected revision");
        }
        validator.validate(request.content(), engine.catalog());
        Instant now = Instant.now();
        CampaignPublication current = current();
        if (current == null) {
            if (request.expectedRevision() != 0) throw conflict();
            CampaignPublication initial = new CampaignPublication(ACTIVE_ID, 1, request.content(), now, administrator);
            try {
                return mongo.insert(initial);
            } catch (DuplicateKeyException exception) {
                throw conflict();
            }
        }
        if (request.expectedRevision() != current.revision()) throw conflict();
        CampaignPublication updated = mongo.findAndModify(
            Query.query(Criteria.where("_id").is(ACTIVE_ID).and("revision").is(request.expectedRevision())),
            new Update().set("content", request.content())
                .set("revision", current.revision() + 1)
                .set("updatedAt", now)
                .set("updatedBy", administrator),
            FindAndModifyOptions.options().returnNew(true),
            CampaignPublication.class
        );
        if (updated == null) throw conflict();
        return updated;
    }

    public CampaignPreviewResponse preview(CampaignPreviewRequest request) {
        if (request == null || request.content() == null || request.levelId() == null || request.levelId() < 1 || request.levelId() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid campaign preview request");
        }
        validator.validate(request.content(), engine.catalog());
        CampaignLevel level = request.content().levels().stream()
            .filter(candidate -> candidate.id().equals(request.levelId()))
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Preview level not found"));
        EngineEvaluationResult result = level.activities() == null
            ? engine.evaluate(new EngineEvaluationRequest(level, request.circuit(), request.home(), 0, null, false))
            : engine.evaluateActivity(level, request.activityType() == null ? "connect" : request.activityType(),
                request.circuit(), request.challenge(), request.baseline(), 0, request.activityAnswer());
        return CampaignPreviewResponse.from(result);
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "CAMPAIGN_REVISION_CONFLICT");
    }
}