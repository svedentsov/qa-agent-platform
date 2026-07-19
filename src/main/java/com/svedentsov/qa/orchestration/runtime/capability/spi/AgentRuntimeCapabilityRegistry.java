package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;

@Component
public class AgentRuntimeCapabilityRegistry {
    private final Map<String, AgentRuntimeCapabilityBinding> bindings;
    private final Map<AgentRuntimeDecisionType, AgentRuntimeCapabilityBinding> decisionFallbacks;

    public AgentRuntimeCapabilityRegistry(List<AgentRuntimeCapabilityBinding> bindings) {
        LinkedHashMap<String, AgentRuntimeCapabilityBinding> indexed = new LinkedHashMap<>();
        Map<AgentRuntimeDecisionType, AgentRuntimeCapabilityBinding> fallbackIndexed =
                new java.util.EnumMap<>(AgentRuntimeDecisionType.class);
        for (AgentRuntimeCapabilityBinding binding : Objects.requireNonNull(bindings, "bindings")) {
            Objects.requireNonNull(binding, "binding");
            if (!binding.mandatoryStagesBound()) {
                throw new IllegalStateException(
                        "Runtime capability binding does not declare mandatory stages: "
                                + binding.definition().name()
                );
            }
            String key = normalize(binding.definition().name());
            AgentRuntimeCapabilityBinding previous = indexed.putIfAbsent(key, binding);
            if (previous != null) throw new IllegalStateException("Duplicate runtime capability binding: " + key);
            if (binding.decisionTypeFallback()) {
                for (AgentRuntimeDecisionType type : binding.definition().acceptedDecisionTypes()) {
                    AgentRuntimeCapabilityBinding previousFallback = fallbackIndexed.putIfAbsent(type, binding);
                    if (previousFallback != null) {
                        throw new IllegalStateException("Duplicate runtime capability decision fallback: " + type);
                    }
                }
            }
        }
        this.bindings = Map.copyOf(indexed);
        this.decisionFallbacks = Map.copyOf(fallbackIndexed);
    }

    public Optional<Mono<AgentRuntimeObservation>> execute(
            AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        if (decision == null || decision.type() == null) return Optional.empty();
        AgentRuntimeCapabilityBinding binding = decision.target() == null || decision.target().isBlank()
                ? null
                : bindings.get(normalize(decision.target()));
        if (binding != null && !binding.definition().acceptedDecisionTypes().contains(decision.type())) {
            binding = null;
        }
        if (binding == null) {
            binding = decisionFallbacks.get(decision.type());
        }
        return binding == null ? Optional.empty() : Optional.of(binding.execute(decision, state, taskId));
    }

    public List<AgentRuntimeCapabilityDefinition> definitions() {
        return bindings.values().stream().map(AgentRuntimeCapabilityBinding::definition)
                .sorted(java.util.Comparator.comparing(AgentRuntimeCapabilityDefinition::name)).toList();
    }

    /**
     * Returns only exact, independently named capability extensions.
     *
     * <p>The internal decision-type fallback is an implementation detail of the built-in dispatcher.
     * Its calls are governed by the individual decision-type policies, so treating that dispatcher as
     * an extension would require an unused extra policy and make the production application fail at
     * startup.</p>
     */
    public List<AgentRuntimeCapabilityDefinition> extensionDefinitions() {
        return bindings.values().stream()
                .filter(binding -> !binding.decisionTypeFallback())
                .map(AgentRuntimeCapabilityBinding::definition)
                .sorted(java.util.Comparator.comparing(AgentRuntimeCapabilityDefinition::name))
                .toList();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
