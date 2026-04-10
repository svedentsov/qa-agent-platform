package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.coverage.domain.CoverageAuditorAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class CoverageAuditPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final CoverageAuditorAgent coverageAuditor;

    @Override
    public String getName() {
        return "coverage-audit-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(coverageAuditor)
        );
    }
}
