package com.svedentsov.qa.orchestration.runtime.delegation;

import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.util.Objects;

/** Prevents a process-boundary rollout from silently running without signed authority. */
@Component
class DurableDelegationStartupValidator implements InitializingBean {

    private final DurableDelegationProperties properties;
    private final AgentContextPacketService contextPacketService;

    public DurableDelegationStartupValidator(
            DurableDelegationProperties properties,
            AgentContextPacketService contextPacketService
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.contextPacketService = Objects.requireNonNull(contextPacketService, "contextPacketService");
    }

    @Override
    public void afterPropertiesSet() {
        if (properties.isEnabled()) {
            if (!contextPacketService.enabled()) {
                throw new IllegalStateException(
                        "durable delegation requires app.agent-workflow signed ContextPacket support");
            }
            contextPacketService.validateConfiguration();
        }
    }
}
