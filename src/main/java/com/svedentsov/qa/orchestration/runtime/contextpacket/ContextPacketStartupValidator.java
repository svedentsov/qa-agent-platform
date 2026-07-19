package com.svedentsov.qa.orchestration.runtime.contextpacket;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.util.Objects;

/** Fails startup before any process boundary can run with a partial key ring or no receipt store. */
@Component
final class ContextPacketStartupValidator implements InitializingBean {

    private final AgentContextPacketService service;

    ContextPacketStartupValidator(AgentContextPacketService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public void afterPropertiesSet() {
        if (service.enabled()) {
            service.validateConfiguration();
        }
    }
}
