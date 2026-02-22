package com.example.ragollama.agent.pipelines.knowledge;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.openapi.domain.OpenApiAgent;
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
