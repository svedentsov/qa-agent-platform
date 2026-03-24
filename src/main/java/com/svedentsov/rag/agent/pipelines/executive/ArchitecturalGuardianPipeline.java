package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.architecture.domain.ArchConsistencyMapperAgent;
import com.svedentsov.rag.agent.architecture.domain.ArchitectureReviewSynthesizerAgent;
import com.svedentsov.rag.agent.compliance.domain.PrivacyComplianceAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import com.svedentsov.rag.agent.performance.domain.PerformanceBottleneckFinderAgent;
import com.svedentsov.rag.agent.testanalysis.domain.TestMentorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
class ArchitecturalGuardianPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final ArchConsistencyMapperAgent archConsistencyMapper;
    private final TestMentorAgent testMentorBot;
    private final PerformanceBottleneckFinderAgent performanceBottleneckFinder;
    private final PrivacyComplianceAgent privacyComplianceChecker;
    private final ArchitectureReviewSynthesizerAgent reviewSynthesizer;

    @Override
    public String getName() {
        return "architectural-guardian-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(archConsistencyMapper, testMentorBot, performanceBottleneckFinder, privacyComplianceChecker),
                List.of(reviewSynthesizer)
        );
    }
}
