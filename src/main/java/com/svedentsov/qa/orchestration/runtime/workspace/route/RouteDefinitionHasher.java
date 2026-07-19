package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Строит воспроизводимую контрольную сумму определения маршрута.
 */
@Component
public final class RouteDefinitionHasher {

    public String hash(RouteDefinition definition) {
        if (definition == null) {
            throw new IllegalArgumentException("Нельзя вычислить хеш пустого определения маршрута");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(canonical(definition).getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    public String canonical(RouteDefinition definition) {
        StringBuilder value = new StringBuilder(2048);
        append(value, "route-definition");
        append(value, definition.schemaVersion());
        append(value, definition.definitionId());
        append(value, definition.definitionVersion());
        append(value, definition.journey().name());
        append(value, definition.title());
        append(value, definition.summary());
        append(value, Double.toString(definition.confidence()));
        append(value, definition.steps().size());
        for (RouteStepDefinition step : definition.steps()) {
            append(value, step.stepId());
            append(value, step.parentStepId());
            append(value, step.agentId());
            append(value, step.role().name());
            append(value, step.displayName());
            append(value, step.reasonRu());
            append(value, step.requiredCapabilities().size());
            for (RequiredCapability capability : step.requiredCapabilities()) {
                append(value, capability.id());
                append(value, capability.version());
                append(value, capability.type().name());
                append(value, capability.externalIntegration());
                append(value, capability.writeScope());
            }
            append(value, step.producedEvidence().size());
            for (RequiredEvidence evidence : step.producedEvidence()) {
                append(value, evidence.id());
                append(value, evidence.schemaVersion());
                append(value, evidence.mediaType());
                append(value, evidence.descriptionRu());
                append(value, evidence.immutable());
            }
        }
        CompletionGate gate = definition.completionGate();
        append(value, gate.schemaVersion());
        append(value, gate.requiredEvidenceIds().size());
        gate.requiredEvidenceIds().forEach(item -> append(value, item));
        append(value, gate.allStepsRequired());
        append(value, gate.approvalRequired());
        append(value, gate.executionReceiptRequired());
        append(value, gate.failClosed());
        append(value, definition.alternatives().size());
        for (AgentTaskWorkspaceRouteAlternative alternative : definition.alternatives()) {
            append(value, alternative.routeKey());
            append(value, alternative.label());
            append(value, alternative.reason());
            append(value, alternative.agentIds().size());
            alternative.agentIds().forEach(item -> append(value, item));
        }
        append(value, definition.outcome().resultItems().size());
        definition.outcome().resultItems().forEach(item -> append(value, item));
        append(value, definition.outcome().safetyNotice());
        append(value, definition.outcome().evidenceRequirements().size());
        definition.outcome().evidenceRequirements().forEach(item -> append(value, item));
        return value.toString();
    }

    private static void append(StringBuilder target, Object raw) {
        String value = raw == null ? "" : String.valueOf(raw);
        target.append(value.length()).append(':').append(value).append('|');
    }
}
