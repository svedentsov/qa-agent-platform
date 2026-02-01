package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.knowledgegaps.domain.KnowledgeGapClustererAgent;
import com.example.ragollama.agent.knowledgegaps.domain.KnowledgeGapFetcherAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class KnowledgeExpansionPipeline implements AgentPipeline {

    private final KnowledgeGapFetcherAgent fetcherAgent;
    private final KnowledgeGapClustererAgent clustererAgent;

    @Override
    public String getName() {
        return "knowledge-expansion-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(fetcherAgent),
                List.of(clustererAgent)
        );
    }
}
