package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.GitCommitAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер-фасад для выполнения Git-коммита.
 * <p>
 * Предоставляет именованную точку входа для вызова {@link GitCommitAgent}
 * через `AgentOrchestratorService`.
 */
@Component
@RequiredArgsConstructor
public class GitCommitPipeline implements AgentPipeline {

    private final GitCommitAgent gitCommitAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "git-commit-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitCommitAgent)
        );
    }
}
