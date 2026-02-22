package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.testcases.application.service.TestCaseDetailAgent;
import com.example.ragollama.testcases.application.service.TestCaseDraftAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestCaseWorkflowPipeline implements AgentPipeline {

    private final TestCaseDraftAgent draftAgent;
    private final TestCaseDetailAgent detailAgent;

    @Override
    public String getName() {
        return "test-case-workflow-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(draftAgent),
                List.of(detailAgent)
        );
    }
}
