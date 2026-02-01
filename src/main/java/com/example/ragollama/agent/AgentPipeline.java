package com.example.ragollama.agent;

import java.util.List;

public interface AgentPipeline {
    String getName();
    List<List<QaAgent>> getStages();
}
