package com.svedentsov.rag.agent;

import java.util.List;

public interface AgentPipeline {
    String getName();

    List<List<QaAgent>> getStages();
}
