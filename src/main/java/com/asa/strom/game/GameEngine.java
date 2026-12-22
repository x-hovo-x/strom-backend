package com.asa.strom.game;

import com.asa.strom.game.domain.CampaignContent;
import com.asa.strom.game.domain.CatalogComponent;
import com.asa.strom.game.domain.EngineEvaluationRequest;
import com.asa.strom.game.domain.EngineEvaluationResult;
import jakarta.annotation.PreDestroy;
import org.graalvm.polyglot.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.*;

@Component
public class GameEngine {

    private final Engine engine = Engine.newBuilder().option("engine.WarnInterpreterOnly", "false").build();
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor();
    private final Semaphore slots = new Semaphore(2);
    private final Source source;
    private final JsonMapper objectMapper;
    private final CampaignContent campaign;
    private final CampaignContent previousCampaign;
    private final PreviousHints previousHints;
    private final CampaignContent previousContentReview;
    private final List<CatalogComponent> catalog;

    public GameEngine() throws IOException {
        objectMapper = JsonMapper.builder().build();
        String campaignJson = resource("game/campaign.json");
        previousCampaign = objectMapper.readValue(resource("game/campaign.v1.json"), CampaignContent.class);
        previousHints = objectMapper.readValue(resource("game/learning-hints.json"), PreviousHints.class);
        previousContentReview = objectMapper.readValue(resource("game/content-review.json"), CampaignContent.class);
        String catalogJson = resource("game/catalog.json");
        campaign = objectMapper.readValue(campaignJson, CampaignContent.class);
        catalog = objectMapper.readValue(catalogJson, new TypeReference<>() {});
        String script = "const catalog = " + catalogJson + ";\nconst campaign = " + campaignJson + ";\n"
            + module("game/catalog.js", "catalogModule", "COMPONENTS, componentByType")
            + "const {componentByType} = catalogModule;\n"
            + module("physics/solver.js", "solverModule", "solveCircuit")
            + module("game/home-model.js", "homeModule", "createHome, upgradeHome, evaluateHome, validateHomeMission, assessHomeEfficiency, validHome")
            + "const {upgradeHome, validHome: modelValidHome} = homeModule;\n"
            + "const {assessHomeEfficiency} = homeModule;\n"
            + module("game/state.js", "stateModule", "validCircuit, validHome")
            + module("game/campaign.js", "campaignModule", "validateLevel, scoreLevel")
            + """
                (json) => {
                  const input = JSON.parse(json);
                  const {level, circuit, home, hintsUsed, calculationAnswer} = input;
                  const rawHome = home ?? circuit?.home;
                  const submittedHome = rawHome == null ? rawHome : homeModule.upgradeHome(rawHome);
                  if (!stateModule.validCircuit(circuit, catalogModule.COMPONENTS)
                    || (rawHome != null && !homeModule.validHome(rawHome))) {
                    return JSON.stringify({invalid: true, complete: false});
                  }
                  if (input.saveOnly) return JSON.stringify({invalid: false});
                  const simulation = solverModule.solveCircuit(circuit);
                  if (simulation.fault?.code === 'invalidCircuit') {
                    return JSON.stringify({invalid: true, complete: false});
                  }
                  const validation = level.kind === 'home'
                    ? homeModule.validateHomeMission(level, submittedHome)
                    : campaignModule.validateLevel(level, circuit, simulation);
                  const calculationCorrect = !level.calculation || (Number.isFinite(calculationAnswer)
                    && Math.abs(calculationAnswer - level.calculation.answer) <= level.calculation.tolerance
                      + Number.EPSILON * Math.max(1, Math.abs(level.calculation.answer)));
                  if (!calculationCorrect) {
                    validation.complete = false;
                    validation.failures.push({code: 'calculationAnswer'});
                  }
                  const score = validation.complete
                    ? campaignModule.scoreLevel(level, circuit, {hintsUsed, calculationCorrect, home: submittedHome}) : null;
                  return JSON.stringify({...validation, score, simulation});
                }
                """;
        source = Source.newBuilder("js", script, "game-engine.js").buildLiteral();
    }

    public CampaignContent campaign() {
        return campaign;
    }

    public CampaignContent previousCampaign() {
        return previousCampaign;
    }

    public PreviousHints previousHints() {
        return previousHints;
    }

    public CampaignContent previousContentReview() {
        return previousContentReview;
    }

    public List<CatalogComponent> catalog() {
        return catalog;
    }

    public EngineEvaluationResult evaluate(EngineEvaluationRequest input) {
        if (!slots.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Game engine is busy; retry shortly");
        }
        try (Context context = Context.newBuilder("js").engine(engine)
            .allowHostAccess(HostAccess.NONE).allowHostClassLookup(name -> false).build()) {
            ScheduledFuture<?> deadline = deadlines.schedule(() -> context.close(true), 15, TimeUnit.SECONDS);
            try {
                String result = context.eval(source).execute(objectMapper.writeValueAsString(input)).asString();
                return objectMapper.readValue(result, EngineEvaluationResult.class);
            } catch (PolyglotException ex) {
                if (ex.isCancelled()) {
                    throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Game validation exceeded its time limit");
                }
                throw new IllegalStateException("Shared game engine execution failed", ex);
            } finally {
                deadline.cancel(false);
            }
        } finally {
            slots.release();
        }
    }

    private static String module(String path, String name, String exports) throws IOException {
        String script = resource(path).replaceAll("(?m)^import .*;\\s*$", "")
            .replaceAll("(?m)^export (?=(?:const|function|class) )", "");
        return "const " + name + " = (() => {\n" + script + "\nreturn {" + exports + "};\n})();\n";
    }

    private static String resource(String path) throws IOException {
        return new ClassPathResource("game-engine/" + path).getContentAsString(StandardCharsets.UTF_8);
    }

    public record PreviousHints(Integer schemaVersion,
                                java.util.Map<String, List<com.asa.strom.game.domain.LocalizedText>> previousHints,
                                java.util.Map<String, List<com.asa.strom.game.domain.LocalizedText>> authoredHints) {
    }

    @PreDestroy
    public void close() {
        deadlines.shutdownNow();
        engine.close();
    }
}