package com.svedentsov.qa.agent.pipelines.knowledge;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.optimization.CurationCandidateFinderAgent;
import com.svedentsov.qa.optimization.DocumentEnhancerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class KnowledgeCurationPipeline implements AgentPipeline {

    private final CurationCandidateFinderAgent finderAgent;
    private final DocumentEnhancerAgent enhancerAgent;

    @Override
    public String getName() {
        return "knowledge-curation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(finderAgent),
                List.of(enhancerAgent)
        );
    }
}
