package com.example.ragollama.agent.pipelines.knowledge;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.knowledgegraph.domain.CypherQueryGeneratorAgent;
import com.example.ragollama.agent.knowledgegraph.domain.KnowledgeAggregatorAgent;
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
