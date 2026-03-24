package com.svedentsov.rag.agent.pipelines.knowledge;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.feedback.domain.KnowledgeGapFetcherAgent;
import com.svedentsov.rag.agent.knowledgegaps.domain.KnowledgeGapClustererAgent;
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
