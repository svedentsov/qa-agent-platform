package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.UniversalTestCaseDetailAgent;
import com.example.ragollama.tms.application.service.agents.UniversalTestCaseDraftAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для полного workflow генерации тест-кейсов.
 * Этап 1: Генерация черновиков (UniversalTestCaseDraftAgent)
 * Этап 2: Детализация тест-кейсов (UniversalTestCaseDetailAgent)
 */
@Component
@RequiredArgsConstructor
public class TestCaseWorkflowPipeline implements AgentPipeline {

    private final UniversalTestCaseDraftAgent draftAgent;
    private final UniversalTestCaseDetailAgent detailAgent;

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