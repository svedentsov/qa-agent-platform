package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.FileSystemAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер-фасад для выполнения операций с файловой системой.
 * <p>
 * Предоставляет именованную точку входа для вызова {@link FileSystemAgent}
 * через `AgentOrchestratorService`.
 */
@Component
@RequiredArgsConstructor
public class FileOpsPipeline implements AgentPipeline {

    private final FileSystemAgent fileSystemAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "file-ops-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(fileSystemAgent)
        );
    }
}
