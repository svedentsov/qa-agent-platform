package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.TestDebtAnalyzerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestDebtReportPipeline implements AgentPipeline {

    private final TestDebtAnalyzerAgent testDebtAnalyzerAgent;

    @Override
    public String getName() {
        return "test-debt-report-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(testDebtAnalyzerAgent)
        );
    }
}
