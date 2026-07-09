package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeFingerprintService;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTaskRuntimeProfileServiceTest {

    private final AgentRuntimeModeRegistry registry = new AgentRuntimeModeRegistry();
    private final AgentRuntimeModeFingerprintService fingerprintService = new AgentRuntimeModeFingerprintService();
    private final AgentTaskRuntimeProfileService service = new AgentTaskRuntimeProfileService(
            registry,
            fingerprintService,
            new ObjectMapper()
    );

    @Test
    void freezesRequestedRuntimeModeWithStableFingerprint() {
        AgentTaskRuntimeProfileSnapshot snapshot = service.freeze("ARCHITECT_PLAN");

        assertThat(snapshot.runtimeModeId()).isEqualTo(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        assertThat(snapshot.fingerprint()).isEqualTo(fingerprintService.fingerprint(registry.required("ARCHITECT_PLAN")));
        assertThat(snapshot.allowedAgentIds()).contains(
                "architectural-health-governor",
                "autonomous-maintenance",
                "git-inspector",
                "code-parser",
                "dependency-graph-builder",
                "dependency-graph",
                "arch-consistency-mapper",
                "impact-analyzer",
                "code-quality-impact-estimator",
                "performance-bottleneck-finder",
                "performance-predictor",
                "code-refactoring",
                "refactoring-strategist",
                "architecture-review-synthesizer",
                "prioritization",
                "root-cause-analyzer",
                "test-quality-gate"
        );
        assertThat(snapshot.testing())
                .containsEntry("uiBrowserRequired", true)
                .containsEntry("retestRequiredAfterDefect", true);
        assertThat(service.fingerprintMatches(snapshot.runtimeModeId(), snapshot.fingerprint())).isTrue();
    }

    @Test
    void fallsBackToAgentDefaultForUnknownModeWithoutExpandingRights() {
        AgentTaskRuntimeProfileSnapshot snapshot = service.freeze("unknown-mode");

        assertThat(snapshot.runtimeModeId()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        assertThat(snapshot.fingerprint()).startsWith("mode_");
        assertThat(snapshot.mutations()).containsEntry("allowDirectSkillMutation", false);
        assertThat(snapshot.allowedAgentIds()).contains(
                "api-contract",
                "data-model",
                "service-layer",
                "component-scaffold",
                "auto-test-generator",
                "contract-test-generator",
                "generated-code-aggregator",
                "incident-commander",
                "bug-report-summarizer",
                "bug-duplicate-detector",
                "bug-report-enhancer",
                "bug-repro-script-generator",
                "root-cause-analyzer",
                "architectural-health-governor",
                "autonomous-maintenance",
                "git-inspector",
                "code-parser",
                "dependency-graph-builder",
                "dependency-graph",
                "arch-consistency-mapper",
                "impact-analyzer",
                "code-quality-impact-estimator",
                "performance-bottleneck-finder",
                "performance-predictor",
                "code-refactoring",
                "refactoring-strategist",
                "architecture-review-synthesizer",
                "prioritization",
                "user-behavior-simulator",
                "accessibility-auditor",
                "ux-heuristics-evaluator",
                "hierarchical-checklist-builder",
                "test-data-ops-orchestrator",
                "test-data-conversational",
                "synthetic-data-builder",
                "data-generator",
                "dp-synthetic-data-generator",
                "data-subset-masker",
                "rag-test-data-generator",
                "test-data-binding",
                "data-summarizer",
                "chart-generator",
                "mermaid-diagram-generator",
                "executive-governor",
                "jira-metrics-fetcher",
                "git-metrics-fetcher",
                "cicd-metrics-fetcher",
                "cloud-cost-fetcher",
                "metrics-fetcher",
                "engineering-velocity-governor",
                "bug-pattern-detector",
                "defect-trend-miner",
                "defect-economics-modeler",
                "user-feedback-fetcher",
                "user-feedback-clusterer",
                "federated-insights",
                "feature-gap-analyzer",
                "product-portfolio-strategist",
                "roi-synthesizer",
                "sprint-planner",
                "strategic-initiative-planner"
        );
    }

    @Test
    void securityReviewProfileAllowsRbacAndComplianceRouteAgents() {
        AgentTaskRuntimeProfileSnapshot snapshot = service.freeze(AgentRuntimeModeRegistry.SECURITY_REVIEW);

        assertThat(snapshot.runtimeModeId()).isEqualTo(AgentRuntimeModeRegistry.SECURITY_REVIEW);
        assertThat(snapshot.allowedAgentIds()).contains(
                "policy-guardian",
                "rbac-extractor",
                "auth-risk-detector",
                "sast",
                "auth-test-builder",
                "fuzzing-test-generator",
                "privacy-compliance-checker",
                "geo-legal-navigator",
                "data-contract-enforcer",
                "sca-compliance",
                "dast-test-generator",
                "security-log-analyzer",
                "security-risk-scorer",
                "compliance-report-generator",
                "security-report-aggregator",
                "test-quality-gate"
        );
    }
}
