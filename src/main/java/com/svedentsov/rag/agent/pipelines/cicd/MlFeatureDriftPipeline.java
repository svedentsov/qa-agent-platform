package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.mlops.domain.MlDriftGuardAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class MlFeatureDriftPipeline implements AgentPipeline {

    private final MlDriftGuardAgent driftGuardAgent;

    @Override
    public String getName() {
        return "ml-feature-drift-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(driftGuardAgent));
    }
}
