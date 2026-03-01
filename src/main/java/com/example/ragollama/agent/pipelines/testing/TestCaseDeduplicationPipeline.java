package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseDeduplicatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestCaseDeduplicationPipeline implements AgentPipeline {
    private final TestCaseDeduplicatorAgent deduplicatorAgent;

    @Override
    public String getName() {
        return "test-case-deduplication-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(deduplicatorAgent)
        );
    }
}
