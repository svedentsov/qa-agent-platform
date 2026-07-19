package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityBinding;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityDefinition;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Регистрирует все встроенные действия как один явный запасной обработчик типов решений. */
final class AgentRuntimeBuiltInCapabilityBinding implements AgentRuntimeCapabilityBinding {

    private static final String BINDING_NAME = "runtime-built-in-dispatcher";

    private final AgentRuntimeBuiltInCapabilityRegistry builtIns;
    private final AgentRuntimeCapabilityDefinition definition;

    AgentRuntimeBuiltInCapabilityBinding(AgentRuntimeBuiltInCapabilityRegistry builtIns) {
        this.builtIns = Objects.requireNonNull(builtIns, "builtIns");
        AgentCapability descriptor = new AgentCapability(
                BINDING_NAME,
                AgentCapabilityType.RUNTIME_ACTION,
                "Внутренняя привязка встроенных действий среды выполнения.",
                CapabilityProfile.AGENT,
                false,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of("internal", true, "discoverable", false),
                List.of("internal", "runtime")
        );
        this.definition = new AgentRuntimeCapabilityDefinition(
                descriptor,
                builtIns.snapshot().keySet(),
                null
        );
    }

    @Override
    public AgentRuntimeCapabilityDefinition definition() {
        return definition;
    }

    @Override
    public boolean decisionTypeFallback() {
        return true;
    }

    @Override
    public boolean mandatoryStagesBound() {
        return true;
    }

    @Override
    public Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        RuntimeCapabilityExecutor executor = decision == null ? null : builtIns.find(decision.type());
        if (executor == null) {
            return Mono.just(new AgentRuntimeObservation(
                    BINDING_NAME,
                    AgentRuntimeObservation.Status.FAILURE,
                    "Для типа решения не настроен встроенный исполнитель.",
                    Map.of("failureCode", "BUILT_IN_CAPABILITY_NOT_CONFIGURED")
            ));
        }
        return executor.execute(decision, state, taskId);
    }
}
