package com.example.ragollama.agent.pipelines.executive;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.architecture.domain.ArchConsistencyMapperAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ArchConsistencyMappingPipeline implements AgentPipeline {

    private final ArchConsistencyMapperAgent archConsistencyMapperAgent;

    @Override
    public String getName() {
        return "arch-consistency-mapping-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(archConsistencyMapperAgent)
        );
    }
}
