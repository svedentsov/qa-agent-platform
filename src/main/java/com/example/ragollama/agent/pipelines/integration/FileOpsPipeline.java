package com.example.ragollama.agent.pipelines.integration;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.filesystem.domain.FileSystemAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class FileOpsPipeline implements AgentPipeline {

    private final FileSystemAgent fileSystemAgent;

    @Override
    public String getName() {
        return "file-ops-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(fileSystemAgent)
        );
    }
}
