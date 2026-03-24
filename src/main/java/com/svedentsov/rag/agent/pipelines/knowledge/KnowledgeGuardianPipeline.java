package com.svedentsov.rag.agent.pipelines.knowledge;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.optimization.CurationActionAgent;
import com.svedentsov.rag.optimization.KnowledgeConsistencyGuardianAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class KnowledgeGuardianPipeline implements AgentPipeline {

    private final KnowledgeConsistencyGuardianAgent guardianAgent;
    private final CurationActionAgent actionAgent;

    @Override
    public String getName() {
        return "knowledge-guardian-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(guardianAgent),
                List.of(actionAgent)
        );
    }
}
