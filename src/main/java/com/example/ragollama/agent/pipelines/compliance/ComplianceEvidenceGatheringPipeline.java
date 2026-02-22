package com.example.ragollama.agent.pipelines.compliance;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.compliance.domain.ComplianceReportGeneratorAgent;
import com.example.ragollama.agent.compliance.domain.RequirementLinkerAgent;
import com.example.ragollama.agent.coverage.domain.TestGapAnalyzerAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import com.example.ragollama.agent.security.domain.SastAgent;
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
