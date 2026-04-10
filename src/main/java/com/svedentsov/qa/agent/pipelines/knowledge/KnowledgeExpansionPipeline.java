package com.svedentsov.qa.agent.pipelines.knowledge;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.feedback.domain.KnowledgeGapFetcherAgent;
import com.svedentsov.qa.agent.knowledgegaps.domain.KnowledgeGapClustererAgent;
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
