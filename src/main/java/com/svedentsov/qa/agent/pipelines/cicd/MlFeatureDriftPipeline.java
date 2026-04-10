package com.svedentsov.qa.agent.pipelines.cicd;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.mlops.domain.MlDriftGuardAgent;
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
