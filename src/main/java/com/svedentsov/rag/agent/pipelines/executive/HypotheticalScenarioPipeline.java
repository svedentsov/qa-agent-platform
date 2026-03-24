package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.cognitive.HypotheticalScenarioAgent;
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
