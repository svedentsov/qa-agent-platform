package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseBulkOperationsAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для массовых операций над тест-кейсами.
 * Оборачивает TestCaseBulkOperationsAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCaseBulkOperationsPipeline implements AgentPipeline {

    private final TestCaseBulkOperationsAgent bulkOperationsAgent;

    @Override
    public String getName() {
        return "test-case-bulk-operations";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(bulkOperationsAgent)
        );
    }
}
