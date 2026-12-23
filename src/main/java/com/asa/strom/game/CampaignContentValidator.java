package com.asa.strom.game;

import com.asa.strom.game.domain.*;
import com.asa.strom.game.validation.CircuitValidator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class CampaignContentValidator {
    private static final Set<String> RULE_KINDS = Set.of("powered", "componentCount", "sourceCurrent", "equivalentResistance",
        "branchCurrent", "voltage", "series", "parallel", "parameter", "power", "meterPlacement", "meterInRange",
        "protectionTrip", "protectionState", "warningPresent", "terminalConnection", "switchControl", "homeMission");

    private final CircuitValidator circuits = new CircuitValidator();

    public void validate(CampaignContent content, List<CatalogComponent> catalog) {
        if (content == null || !Integer.valueOf(1).equals(content.schemaVersion())
            || content.chapters() == null || content.chapters().size() != 10
            || content.levels() == null || content.levels().size() != 100
            || content.curriculumReferences() == null || content.curriculumReferences().size() > 100) {
            reject("Campaign must contain schema version 1, ten chapters and one hundred levels");
        }

        Set<Integer> chapterIds = new HashSet<>();
        for (int chapterIndex = 0; chapterIndex < content.chapters().size(); chapterIndex++) {
            CampaignChapter chapter = content.chapters().get(chapterIndex);
            if (chapter == null || chapter.id() == null || chapter.id() < 1 || chapter.id() > 10 || !chapterIds.add(chapter.id())) {
                reject("Chapter IDs must be unique values from 1 to 10");
            }
            if (chapter.id() != chapterIndex + 1) reject("Chapters must be ordered from 1 to 10");
            localized(chapter.title(), 160, "chapter title");
            localized(chapter.description(), 2000, "chapter description");
        }
        if (chapterIds.size() != 10) reject("Every chapter from 1 to 10 is required");

        Set<Integer> levelIds = new HashSet<>();
        Set<String> componentTypes = new HashSet<>();
        Map<String, CatalogComponent> componentsByType = catalog.stream()
            .collect(java.util.stream.Collectors.toMap(CatalogComponent::type, component -> component));
        componentTypes.addAll(componentsByType.keySet());
        for (int levelIndex = 0; levelIndex < content.levels().size(); levelIndex++) {
            CampaignLevel level = content.levels().get(levelIndex);
            if (level == null || level.id() == null || level.id() != levelIndex + 1) reject("Levels must be ordered from 1 to 100");
            validateLevel(level, chapterIds, componentTypes, componentsByType, catalog, levelIds);
        }
        if (levelIds.size() != 100) reject("Every level from 1 to 100 is required");

        Set<String> referenceIds = new HashSet<>();
        for (CurriculumReference reference : content.curriculumReferences()) {
            if (reference == null || reference.id() == null || reference.id().isBlank() || reference.id().length() > 80
                || !referenceIds.add(reference.id()) || reference.url() == null || reference.url().length() > 500) {
                reject("Curriculum references need unique IDs and valid HTTPS links");
            }
            localized(reference.title(), 200, "reference title");
            try {
                URI uri = URI.create(reference.url());
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) reject("Curriculum links must use HTTPS");
            } catch (IllegalArgumentException exception) {
                reject("Curriculum links must use HTTPS");
            }
        }
        for (CampaignLevel level : content.levels()) {
            if (level.curriculumReferences() != null && !referenceIds.containsAll(level.curriculumReferences())) {
                reject("A level refers to an unknown curriculum reference");
            }
        }
    }

    private void validateLevel(CampaignLevel level, Set<Integer> chapterIds, Set<String> componentTypes,
                               Map<String, CatalogComponent> componentsByType, List<CatalogComponent> catalog,
                               Set<Integer> levelIds) {
        if (level == null || level.id() == null || level.id() < 1 || level.id() > 100 || !levelIds.add(level.id())
            || level.chapterId() == null || !chapterIds.contains(level.chapterId())
            || level.chapterId() != (level.id() + 9) / 10
            || level.difficulty() == null || level.difficulty() < 1 || level.difficulty() > 5
            || level.kind() == null || !Set.of("circuit", "home").contains(level.kind())
            || level.xpReward() == null || level.xpReward() < 0 || level.xpReward() > 10000
            || level.starter() == null || level.validationRules() == null || level.validationRules().isEmpty()
            || level.validationRules().size() > 30 || level.availableComponents() == null || level.availableComponents().size() > 30
            || level.prerequisites() == null || level.prerequisites().size() > 100) {
            reject("Each level needs a unique ID, valid chapter, starter, available components and completion rules");
        }
        localized(level.title(), 160, "level title");
        localized(level.description(), 2000, "level description");
        localized(level.instructions(), 5000, "level instructions");
        localized(level.objectives(), 5000, "learning objectives");
        if (level.hints() == null || level.hints().isEmpty() || level.hints().size() > 10) reject("Each level needs between one and ten hints");
        for (LocalizedText hint : level.hints()) localized(hint, 2000, "hint");
        validateActivities(level.activities());
        if (!circuits.isValid(level.starter(), catalog)) reject("A level starter contains invalid circuit data");
        if (!componentTypes.containsAll(level.availableComponents())) reject("A level refers to an unknown available component");
        if (level.requiredComponents() != null && level.requiredComponents().entrySet().stream()
            .anyMatch(entry -> !componentTypes.contains(entry.getKey()) || entry.getValue() == null || entry.getValue() < 1 || entry.getValue() > 150)) {
            reject("Required component counts are invalid");
        }
        if (level.prerequisites().stream().anyMatch(id -> id == null || id < 1 || id >= level.id())) {
            reject("Prerequisites must refer to an earlier level");
        }
        if (level.curriculumBand() != null && !Set.of("core", "additional", "enrichment").contains(level.curriculumBand())) {
            reject("Unknown curriculum band");
        }
        if (level.curriculumTopics() != null && level.curriculumTopics().size() > 30) reject("Too many curriculum topics");
        if (level.curriculumReferences() != null && level.curriculumReferences().size() > 30) reject("Too many curriculum references");
        if (level.calculation() != null) validateCalculation(level.calculation());
        Map<String, CircuitComponent> starterComponents = level.starter().components().stream()
            .collect(java.util.stream.Collectors.toMap(CircuitComponent::id, component -> component));
        for (ValidationRule rule : level.validationRules()) {
            validateRule(level, rule, starterComponents, componentsByType);
        }
        boolean hasHomeMission = level.validationRules().stream().anyMatch(rule -> "homeMission".equals(rule.kind()));
        if (hasHomeMission != "home".equals(level.kind())) reject("Home levels must use home-mission rules, and circuit levels may not");
        if (hasHomeMission && level.validationRules().stream().filter(rule -> "homeMission".equals(rule.kind()))
            .anyMatch(rule -> rule.mission() != level.id() - 90)) reject("Home mission rule must match its level ID");
    }

    private static void validateActivities(MissionActivities activities) {
        if (activities == null || !activities.completeSet()) reject("Each mission needs connect, repair and calculate activities");
        for (MissionActivities.MissionActivity activity : List.of(activities.connect(), activities.repair())) {
            localized(activity.title(), 160, "activity title");
            localized(activity.instructions(), 3000, "activity instructions");
            if (activity.hints() == null || activity.hints().size() != 3) reject("Each activity needs three progressive hints");
            for (LocalizedText hint : activity.hints()) localized(hint, 1000, "activity hint");
            if (activity.fault() != null && !Set.of("auto", "openConnection", "disconnectSignal").contains(activity.fault())) {
                reject("Unsupported repair fault");
            }
        }
        MissionActivities.MissionCalculation calculation = activities.calculate();
        localized(calculation.title(), 160, "calculation title");
        localized(calculation.prompt(), 1500, "calculation prompt");
        if (calculation.formula() == null || calculation.formula().isBlank() || calculation.formula().length() > 200
            || calculation.unit() == null || calculation.unit().isBlank() || calculation.unit().length() > 20
            || !finite(calculation.answer()) || !finite(calculation.tolerance()) || calculation.tolerance() < 0
            || calculation.values() == null || calculation.values().size() > 20) {
            reject("Calculation activity needs a finite answer, non-negative tolerance, formula and unit");
        }
        if (calculation.values().values().stream().anyMatch(value -> !finite(value))) reject("Calculation values must be finite");
        if (calculation.hints() == null || calculation.hints().size() != 3) reject("Calculation activity needs three progressive hints");
        for (LocalizedText hint : calculation.hints()) localized(hint, 1000, "calculation hint");
    }

    private static void validateCalculation(Calculation calculation) {
        if (calculation.quantity() == null || !Set.of("current", "voltage", "resistance", "power", "energy", "time").contains(calculation.quantity())
            || !finite(calculation.answer()) || calculation.tolerance() == null || !finite(calculation.tolerance())
            || calculation.tolerance() < 0 || calculation.unit() == null || calculation.unit().length() > 20) {
            reject("Calculation targets need a known quantity, finite answer and tolerance, and a unit");
        }
        localized(calculation.prompt(), 1000, "calculation prompt");
    }

    private static void validateRule(CampaignLevel level, ValidationRule rule, Map<String, CircuitComponent> starterComponents,
                                     Map<String, CatalogComponent> componentsByType) {
        if (rule == null || !RULE_KINDS.contains(rule.kind())) reject("A level contains an unsupported completion rule");
        if (rule.tolerance() != null && (!finite(rule.tolerance()) || rule.tolerance() < 0)) reject("Rule tolerances must be finite and non-negative");
        switch (rule.kind()) {
            case "powered" -> {
                if (rule.type() != null && !componentsByType.containsKey(rule.type())) reject("Powered rule refers to an unknown component type");
                if (rule.componentId() != null && !starterComponents.containsKey(rule.componentId())) reject("Powered rule refers to an unknown starter component");
                if (rule.count() != null && (rule.count() < 1 || rule.count() > 150)) reject("Powered count is invalid");
                if (rule.minCurrent() != null && (!finite(rule.minCurrent()) || rule.minCurrent() < 0)) reject("Minimum current is invalid");
                if (rule.maxCurrent() != null && (!finite(rule.maxCurrent()) || rule.maxCurrent() < 0
                    || (rule.minCurrent() != null && rule.maxCurrent() < rule.minCurrent()))) reject("Maximum current is invalid");
            }
            case "componentCount" -> {
                if (!componentsByType.containsKey(rule.type()) || rule.count() == null || rule.count() < 0 || rule.count() > 150) reject("Component-count rule is invalid");
            }
            case "sourceCurrent", "equivalentResistance" -> numericTarget(rule);
            case "power" -> {
                numericTarget(rule);
                if (rule.componentId() != null) starterComponent(rule.componentId(), starterComponents);
            }
            case "branchCurrent", "voltage" -> {
                numericTarget(rule);
                starterComponent(rule.componentId(), starterComponents);
            }
            case "series", "parallel" -> {
                if (rule.componentIds() == null || rule.componentIds().size() < 2 || rule.componentIds().size() > 150
                    || rule.componentIds().stream().distinct().count() != rule.componentIds().size()
                    || !starterComponents.keySet().containsAll(rule.componentIds())) reject("Topology rule has invalid component references");
            }
            case "parameter" -> {
                starterComponent(rule.componentId(), starterComponents);
                if (rule.param() == null || rule.param().isBlank() || rule.param().length() > 80 || rule.value() == null
                    || (rule.value() instanceof Number number && !Double.isFinite(number.doubleValue()))
                    || !(rule.value() instanceof Number || rule.value() instanceof String || rule.value() instanceof Boolean)) {
                    reject("Parameter rule is invalid");
                }
            }
            case "meterPlacement" -> {
                starterComponent(rule.componentId(), starterComponents);
                starterComponent(rule.targetComponentId(), starterComponents);
                if (!Set.of("current", "voltage").contains(rule.mode())) reject("Meter placement mode must be current or voltage");
            }
            case "meterInRange", "protectionTrip" -> starterComponent(rule.componentId(), starterComponents);
            case "protectionState" -> {
                starterComponent(rule.componentId(), starterComponents);
                if (rule.tripped() == null) reject("Protection-state rule must declare its expected state");
            }
            case "warningPresent" -> {
                if (rule.code() == null || rule.code().isBlank() || rule.code().length() > 80) reject("Warning rule needs a warning code");
                if (rule.componentId() != null) starterComponent(rule.componentId(), starterComponents);
            }
            case "terminalConnection" -> {
                validTerminal(rule.from(), starterComponents, componentsByType);
                validTerminal(rule.to(), starterComponents, componentsByType);
            }
            case "switchControl" -> {
                CircuitComponent control = starterComponent(rule.componentId(), starterComponents);
                CircuitComponent target = starterComponent(rule.targetComponentId(), starterComponents);
                if (!"switch".equals(control.type()) || control.id().equals(target.id())) reject("Switch-control rule needs a switch and a different target component");
            }
            case "homeMission" -> {
                if (!"home".equals(level.kind()) || rule.mission() == null || rule.mission() < 1 || rule.mission() > 10) {
                    reject("Home mission rules must refer to a home mission from 1 to 10");
                }
            }
            default -> reject("Unsupported completion rule");
        }
    }

    private static void numericTarget(ValidationRule rule) {
        if (!(rule.value() instanceof Number value) || !Double.isFinite(value.doubleValue())
            || rule.tolerance() == null || !Double.isFinite(rule.tolerance()) || rule.tolerance() < 0) {
            reject("Numeric rules need finite target values and tolerances");
        }
    }

    private static CircuitComponent starterComponent(String id, Map<String, CircuitComponent> starterComponents) {
        if (id == null || !starterComponents.containsKey(id)) reject("Completion rule refers to an unknown starter component");
        return starterComponents.get(id);
    }

    private static void validTerminal(String reference, Map<String, CircuitComponent> starterComponents,
                                      Map<String, CatalogComponent> componentsByType) {
        if (reference == null || !reference.matches("^[A-Za-z0-9_-]+:[A-Za-z0-9_-]+$")) reject("Terminal connection reference is malformed");
        String[] parts = reference.split(":", 2);
        CircuitComponent component = starterComponents.get(parts[0]);
        CatalogComponent type = component == null ? null : componentsByType.get(component.type());
        if (type == null || type.terminals() == null || !type.terminals().contains(parts[1])) reject("Terminal connection refers to an unknown terminal");
    }

    private static boolean finite(Number value) {
        return value != null && Double.isFinite(value.doubleValue());
    }

    private static void localized(LocalizedText value, int maximumLength, String field) {
        if (value == null || text(value.de(), maximumLength) == false || text(value.en(), maximumLength) == false
            || text(value.ru(), maximumLength) == false) {
            reject("Every " + field + " must have German, English and Russian text");
        }
    }

    private static boolean text(String value, int maximumLength) {
        return value != null && !value.isBlank() && value.length() <= maximumLength;
    }

    private static void reject(String message) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}