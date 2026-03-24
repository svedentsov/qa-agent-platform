package com.svedentsov.rag.agent.pipelines.compliance;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.compliance.domain.ComplianceReportGeneratorAgent;
import com.svedentsov.rag.agent.compliance.domain.RequirementLinkerAgent;
import com.svedentsov.rag.agent.coverage.domain.TestGapAnalyzerAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import com.svedentsov.rag.agent.security.domain.SastAgent;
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
