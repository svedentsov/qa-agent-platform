package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskRuntimeProfileSnapshot;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Закрытая проверка структуры, возможностей, профиля и снимка маршрута.
 */
@Component
public final class WorkspaceRouteDefinitionValidator {

    public void validateCatalog(Collection<WorkspaceRouteProvider> providers) {
        if (providers == null) {
            throw invalid("ROUTE_PROVIDER_SET_MISSING", "Не передан набор поставщиков маршрутов");
        }
        Set<WorkspaceJourney> journeys = EnumSet.noneOf(WorkspaceJourney.class);
        Set<String> definitionIds = new HashSet<>();
        for (WorkspaceRouteProvider provider : providers) {
            if (provider == null || provider.journey() == null || provider.definition() == null) {
                throw invalid("ROUTE_PROVIDER_INVALID", "Поставщик маршрута не содержит сценарий или определение");
            }
            if (!journeys.add(provider.journey())) {
                throw invalid("DUPLICATE_JOURNEY_PROVIDER", "Повторный поставщик сценария: " + provider.journey());
            }
            RouteDefinition definition = provider.definition();
            if (provider.journey() != definition.journey()) {
                throw invalid("PROVIDER_JOURNEY_MISMATCH", "Поставщик и определение указывают разные сценарии");
            }
            if (!definitionIds.add(definition.definitionId())) {
                throw invalid("DUPLICATE_ROUTE_DEFINITION_ID", "Повторный id определения: " + definition.definitionId());
            }
            validateDefinition(definition);
        }
        Set<WorkspaceJourney> missing = EnumSet.allOf(WorkspaceJourney.class);
        missing.removeAll(journeys);
        if (!missing.isEmpty()) {
            throw invalid("ROUTE_PROVIDER_MISSING", "Нет поставщиков для сценариев: " + missing);
        }
    }

    public void validateDefinition(RouteDefinition definition) {
        if (definition == null) {
            throw invalid("ROUTE_DEFINITION_MISSING", "Определение маршрута отсутствует");
        }
        if (definition.schemaVersion() != RouteDefinition.CURRENT_SCHEMA_VERSION) {
            throw invalid("ROUTE_SCHEMA_UNSUPPORTED", "Неподдерживаемая версия схемы маршрута: " + definition.schemaVersion());
        }
        if (definition.steps().isEmpty()) {
            throw invalid("ROUTE_STEPS_MISSING", "Маршрут должен содержать хотя бы один шаг");
        }
        Map<String, RouteStepDefinition> steps = new HashMap<>();
        Set<String> evidenceIds = new HashSet<>();
        for (RouteStepDefinition step : definition.steps()) {
            if (steps.put(step.stepId(), step) != null) {
                throw invalid("DUPLICATE_ROUTE_STEP", "Повторный id шага: " + step.stepId());
            }
            if (step.requiredCapabilities().isEmpty()) {
                throw invalid("STEP_CAPABILITY_MISSING", "Шаг " + step.stepId() + " не содержит требуемой возможности");
            }
            for (RequiredCapability capability : step.requiredCapabilities()) {
                RequiredCapability known = WorkspaceRouteCapabilities.find(capability.id())
                    .orElseThrow(() -> invalid("UNKNOWN_ROUTE_CAPABILITY", "Неизвестная возможность: " + capability.versionedId()));
                if (!known.equals(capability)) {
                    throw invalid(
                        "ROUTE_CAPABILITY_VERSION_MISMATCH",
                        "Определение возможности не совпадает с каталогом: " + capability.versionedId()
                    );
                }
            }
            for (RequiredEvidence evidence : step.producedEvidence()) {
                if (!evidenceIds.add(evidence.id())) {
                    throw invalid("DUPLICATE_ROUTE_EVIDENCE", "Повторный id доказательства: " + evidence.id());
                }
            }
        }
        for (RouteStepDefinition step : definition.steps()) {
            if (step.parentStepId() != null && !steps.containsKey(step.parentStepId())) {
                throw invalid(
                    "UNKNOWN_ROUTE_PARENT",
                    "Шаг " + step.stepId() + " ссылается на неизвестного родителя " + step.parentStepId()
                );
            }
            if (step.stepId().equals(step.parentStepId())) {
                throw invalid("ROUTE_CYCLE", "Шаг не может быть собственным родителем: " + step.stepId());
            }
        }
        validateAcyclic(steps);
        if (definition.steps().stream().noneMatch(step -> step.parentStepId() == null)) {
            throw invalid("ROUTE_ROOT_MISSING", "Маршрут не содержит корневой шаг");
        }
        Set<String> gateEvidence = new LinkedHashSet<>(definition.completionGate().requiredEvidenceIds());
        if (gateEvidence.size() != definition.completionGate().requiredEvidenceIds().size()) {
            throw invalid("DUPLICATE_GATE_EVIDENCE", "Правило завершения содержит повторные доказательства");
        }
        gateEvidence.removeAll(evidenceIds);
        if (!gateEvidence.isEmpty()) {
            throw invalid("UNKNOWN_GATE_EVIDENCE", "Правило завершения ссылается на неизвестные доказательства: " + gateEvidence);
        }
    }

    public List<String> profileViolations(RouteDefinition definition, AgentTaskRuntimeProfileSnapshot profile) {
        validateDefinition(definition);
        if (profile == null) {
            return List.of();
        }
        Set<String> allowedTypes = new HashSet<>(profile.allowedCapabilityTypes());
        boolean externalAllowed = booleanValue(profile.raw().get("allowExternalIntegrations"));
        boolean writeAllowed = booleanValue(profile.raw().get("allowWriteScopes"));
        List<String> violations = new ArrayList<>();
        for (RouteStepDefinition step : definition.steps()) {
            for (RequiredCapability capability : step.requiredCapabilities()) {
                if (!allowedTypes.contains(capability.type().name())) {
                    violations.add("PROFILE_CAPABILITY_TYPE_FORBIDDEN:" + step.stepId() + ":" + capability.versionedId());
                }
                if (capability.externalIntegration() && !externalAllowed) {
                    violations.add("PROFILE_EXTERNAL_INTEGRATION_FORBIDDEN:" + step.stepId() + ":" + capability.versionedId());
                }
                if (capability.writeScope() && !writeAllowed) {
                    violations.add("PROFILE_WRITE_SCOPE_FORBIDDEN:" + step.stepId() + ":" + capability.versionedId());
                }
            }
        }
        return List.copyOf(violations);
    }

    public void validateForProfile(RouteDefinition definition, AgentTaskRuntimeProfileSnapshot profile) {
        List<String> violations = profileViolations(definition, profile);
        if (!violations.isEmpty()) {
            throw invalid("ROUTE_PROFILE_INCOMPATIBLE", "Профиль запрещает возможности маршрута: " + violations);
        }
    }

    public void validateForExecution(
        RouteDefinitionSnapshot snapshot,
        RouteDefinition currentDefinition,
        RouteDefinitionHasher hasher
    ) {
        if (snapshot == null || snapshot.integrity() != RouteDefinitionIntegrity.VERIFIED) {
            throw invalid("ROUTE_SNAPSHOT_UNVERIFIED", "Непроверенный или старый снимок маршрута запрещено исполнять");
        }
        validateDefinition(currentDefinition);
        String currentHash = hasher.hash(currentDefinition);
        if (snapshot.journey() != currentDefinition.journey()
            || snapshot.schemaVersion() != currentDefinition.schemaVersion()
            || !snapshot.definitionId().equals(currentDefinition.definitionId())
            || snapshot.definitionVersion() != currentDefinition.definitionVersion()
            || !snapshot.definitionHash().equals(currentHash)) {
            throw invalid("ROUTE_SNAPSHOT_MISMATCH", "Замороженное определение маршрута не совпадает с текущим контрактом");
        }
    }

    private void validateAcyclic(Map<String, RouteStepDefinition> steps) {
        Map<String, Integer> colors = new HashMap<>();
        for (String stepId : steps.keySet()) {
            if (colors.getOrDefault(stepId, 0) == 0) {
                visit(stepId, steps, colors, new ArrayDeque<>());
            }
        }
    }

    private void visit(
        String stepId,
        Map<String, RouteStepDefinition> steps,
        Map<String, Integer> colors,
        ArrayDeque<String> path
    ) {
        int color = colors.getOrDefault(stepId, 0);
        if (color == 1) {
            path.addLast(stepId);
            throw invalid("ROUTE_CYCLE", "Обнаружен цикл шагов: " + String.join(" -> ", path));
        }
        if (color == 2) {
            return;
        }
        colors.put(stepId, 1);
        path.addLast(stepId);
        String parent = steps.get(stepId).parentStepId();
        if (parent != null) {
            visit(parent, steps, colors, path);
        }
        path.removeLast();
        colors.put(stepId, 2);
    }

    private static boolean booleanValue(Object value) {
        return value instanceof Boolean flag && flag;
    }

    private static WorkspaceRouteValidationException invalid(String reasonCode, String message) {
        return new WorkspaceRouteValidationException(reasonCode, message);
    }
}
