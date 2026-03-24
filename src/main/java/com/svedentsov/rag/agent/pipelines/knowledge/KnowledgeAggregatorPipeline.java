package com.svedentsov.rag.agent.pipelines.knowledge;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.knowledgegraph.domain.CypherQueryGeneratorAgent;
import com.svedentsov.rag.agent.knowledgegraph.domain.KnowledgeAggregatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class KnowledgeAggregatorPipeline implements AgentPipeline {

    private final CypherQueryGeneratorAgent cypherQueryGeneratorAgent;
    private final KnowledgeAggregatorAgent knowledgeAggregatorAgent;

    @Override
    public String getName() {
        return "knowledge-aggregator-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(cypherQueryGeneratorAgent),
                List.of(knowledgeAggregatorAgent)
        );
    }
}
