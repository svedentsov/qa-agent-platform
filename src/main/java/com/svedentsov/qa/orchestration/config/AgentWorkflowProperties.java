package com.svedentsov.qa.orchestration.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.agent-workflow")
@Getter
@Setter
public class AgentWorkflowProperties {

    private boolean enabled = true;
    private boolean emitTrace = true;
    private boolean strictSideEffectPreflight = true;
    private boolean rolloutWarningsEnabled = true;
}
