package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.CompilerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер-фасад для запуска сборки проекта.
 * <p>
 * Предоставляет именованную точку входа для вызова {@link CompilerAgent}
 * через `AgentOrchestratorService`.
 */
@Component
@RequiredArgsConstructor
public class BuildPipeline implements AgentPipeline {

    private final CompilerAgent compilerAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "build-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(compilerAgent)
        );
    }
}
