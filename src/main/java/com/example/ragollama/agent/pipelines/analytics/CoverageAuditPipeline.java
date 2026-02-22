package com.example.ragollama.agent.pipelines.analytics;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.coverage.domain.CoverageAuditorAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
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
