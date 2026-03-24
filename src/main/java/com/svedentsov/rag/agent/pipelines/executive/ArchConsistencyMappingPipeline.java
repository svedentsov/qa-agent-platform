package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.architecture.domain.ArchConsistencyMapperAgent;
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
