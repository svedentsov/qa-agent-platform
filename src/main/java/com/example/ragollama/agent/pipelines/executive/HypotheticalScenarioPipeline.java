package com.example.ragollama.agent.pipelines.executive;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.cognitive.HypotheticalScenarioAgent;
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
