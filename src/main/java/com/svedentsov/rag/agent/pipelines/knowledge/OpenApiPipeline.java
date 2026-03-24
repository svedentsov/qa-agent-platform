package com.svedentsov.rag.agent.pipelines.knowledge;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.openapi.domain.OpenApiAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class OpenApiPipeline implements AgentPipeline {

    private final OpenApiAgent openApiAgent;

    @Override
    public String getName() {
        return "openapi-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(openApiAgent)
        );
    }
}
