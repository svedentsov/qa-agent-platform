package com.svedentsov.qa.agent.pipelines.compliance;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.compliance.domain.ComplianceReportGeneratorAgent;
import com.svedentsov.qa.agent.compliance.domain.RequirementLinkerAgent;
import com.svedentsov.qa.agent.coverage.domain.TestGapAnalyzerAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import com.svedentsov.qa.agent.security.domain.SastAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ComplianceEvidenceGatheringPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final RequirementLinkerAgent requirementLinker;
    private final SastAgent sastAgent;
    private final TestGapAnalyzerAgent testGapAnalyzer;
    private final ComplianceReportGeneratorAgent reportGenerator;

    @Override
    public String getName() {
        return "compliance-evidence-gathering-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(requirementLinker, sastAgent, testGapAnalyzer),
                List.of(reportGenerator)
        );
    }
}
