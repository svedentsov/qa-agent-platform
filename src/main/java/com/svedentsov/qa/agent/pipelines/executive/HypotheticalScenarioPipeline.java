package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.cognitive.HypotheticalScenarioAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class HypotheticalScenarioPipeline implements AgentPipeline {

    private final HypotheticalScenarioAgent hypotheticalScenarioAgent;

    @Override
    public String getName() {
        return "hypothetical-scenario-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(hypotheticalScenarioAgent)
        );
    }
}
