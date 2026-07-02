package com.svedentsov.qa.agent;

import java.util.List;

public interface AgentPipeline {
    String getName();

    List<List<QaAgent>> getStages();

    default boolean requiresApproval() {
        return false;
    }
}
