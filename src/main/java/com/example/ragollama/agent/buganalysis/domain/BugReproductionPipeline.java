package com.example.ragollama.agent.buganalysis.domain;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class BugReproductionPipeline implements AgentPipeline {

    private final BugReportSummarizerAgent summarizerAgent;
    private final BugReproScriptGeneratorAgent scriptGeneratorAgent;

    @Override
    public String getName() {
        return "bug-reproduction-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(summarizerAgent),
                List.of(scriptGeneratorAgent)
        );
    }
}
