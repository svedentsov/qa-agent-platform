package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeFingerprintService;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Task Runtime Profile Service, используемый в контуре рабочих областей agent runtime.
 */
@Service
public class AgentTaskRuntimeProfileService {

    private final AgentRuntimeModeRegistry registry;
    private final AgentRuntimeModeFingerprintService fingerprintService;
    private final ObjectMapper objectMapper;

    public AgentTaskRuntimeProfileService(
            AgentRuntimeModeRegistry registry,
            AgentRuntimeModeFingerprintService fingerprintService,
            ObjectMapper objectMapper
    ) {
        this.registry = registry;
        this.fingerprintService = fingerprintService;
        this.objectMapper = objectMapper;
    }

    public AgentTaskRuntimeProfileSnapshot freeze(String requestedRuntimeModeId) {
        AgentRuntimeModeSpec spec = registry.find(normalize(requestedRuntimeModeId))
                .orElseGet(() -> registry.required(AgentRuntimeModeRegistry.AGENT_DEFAULT));
        String fingerprint = fingerprintService.fingerprint(spec);
        List<String> allowedTypes = spec.capabilities().allowedTypes().stream()
                .map(Enum::name)
                .sorted()
                .toList();
        AgentTaskRuntimeProfileSnapshot snapshot = new AgentTaskRuntimeProfileSnapshot(
                spec.id(),
                fingerprint,
                hasText(requestedRuntimeModeId) ? "USER_REQUEST" : "CAPABILITY_PROFILE",
                spec.displayName(),
                allowedAgentIds(spec),
                allowedTypes,
                Map.of(
                        "requireApprovalForAnySideEffect", spec.approval().requireApprovalForAnySideEffect(),
                        "requireApprovalForExternalIntegration", spec.approval().requireApprovalForExternalIntegration(),
                        "requireApprovalForWriteScope", spec.approval().requireApprovalForWriteScope(),
                        "requireApprovalForHighRisk", spec.approval().requireApprovalForHighRisk()
                ),
                Map.of(
                        "allowMemoryProposals", spec.mutations().allowMemoryProposals(),
                        "allowSkillUpdateProposals", spec.mutations().allowSkillUpdateProposals(),
                        "allowDirectMemoryMutation", spec.mutations().allowDirectMemoryMutation(),
                        "allowDirectSkillMutation", spec.mutations().allowDirectSkillMutation()
                ),
                Map.of(
                        "uiBrowserRequired", true,
                        "retestRequiredAfterDefect", true
                ),
                raw(spec, fingerprint, allowedTypes)
        );
        return snapshot;
    }

    public boolean fingerprintMatches(String runtimeModeId, String storedFingerprint) {
        if (!hasText(runtimeModeId) || !hasText(storedFingerprint)) {
            return false;
        }
        return registry.find(runtimeModeId)
                .map(fingerprintService::fingerprint)
                .filter(storedFingerprint::equals)
                .isPresent();
    }

    public String toJson(AgentTaskRuntimeProfileSnapshot snapshot) {
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось сериализовать frozen runtime profile", error);
        }
    }

    public AgentTaskRuntimeProfileSnapshot fromJson(String value) {
        if (!hasText(value)) {
            return freeze(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        }
        try {
            return objectMapper.readValue(value, AgentTaskRuntimeProfileSnapshot.class);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to restore frozen runtime profile", error);
        }
    }

    private Map<String, Object> raw(AgentRuntimeModeSpec spec, String fingerprint, List<String> allowedTypes) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("runtimeModeId", spec.id());
        raw.put("displayName", spec.displayName());
        raw.put("description", spec.description());
        raw.put("compatibilityProfile", spec.compatibilityProfile().name());
        raw.put("fingerprint", fingerprint);
        raw.put("allowedCapabilityTypes", allowedTypes);
        raw.put("allowedLevels", spec.capabilities().allowedLevels());
        raw.put("allowedCategories", spec.capabilities().allowedCategories());
        raw.put("allowCustomAgents", spec.capabilities().allowCustomAgents());
        raw.put("allowPipelines", spec.capabilities().allowPipelines());
        raw.put("allowExternalIntegrations", spec.capabilities().allowExternalIntegrations());
        raw.put("allowWriteScopes", spec.capabilities().allowWriteScopes());
        raw.put("readOnlyByDefault", spec.persona().readOnlyByDefault());
        raw.put("delegationEnabled", spec.delegation().enabled());
        raw.put("maxParallelDelegations", spec.delegation().maxParallelDelegations());
        return raw;
    }

    private List<String> allowedAgentIds(AgentRuntimeModeSpec spec) {
        String id = spec.id();
        if (AgentRuntimeModeRegistry.ARCHITECT_PLAN.equals(id)) {
            return List.of(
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
                    "autonomous-developer",
                    "root-cause-analyzer",
                    "test-coverage-analyzer",
                    "self-improving-test-designer",
                    "adversarial-tester",
                    "test-case-reviewer",
                    "test-quality-gate"
            );
        }
        if (AgentRuntimeModeRegistry.TMS_WORKER.equals(id)) {
            return List.of(
                    "tms-chat",
                    "test-case-draft-generator",
                    "test-case-detail-generator",
                    "test-case-generator",
                    "test-case-analyzer",
                    "test-case-bulk-operations",
                    "test-case-pairing-agent",
                    "test-case-recommendation-agent",
                    "test-case-impact-agent",
                    "test-case-observer-agent",
                    "multi-agent-editor",
                    "test-case-reviewer",
                    "test-coverage-analyzer",
                    "test-suite-optimizer",
                    "test-run-analytics",
                    "test-debt-analyzer",
                    "test-integration",
                    "agent-jira-integration",
                    "agent-confluence-integration",
                    "agent-cicd-integration",
                    "self-improving-test-designer",
                    "adversarial-tester",
                    "test-quality-gate"
            );
        }
        if (AgentRuntimeModeRegistry.SECURITY_REVIEW.equals(id)) {
            return List.of(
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
        if (AgentRuntimeModeRegistry.CI_CD_SAFE.equals(id)) {
            return List.of("agent-cicd-integration", "flakiness-tracker", "test-run-analytics");
        }
        return List.of(
                "autonomous-developer",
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
                "incident-commander",
                "root-cause-analyzer",
                "bug-report-summarizer",
                "bug-duplicate-detector",
                "bug-report-enhancer",
                "bug-repro-script-generator",
                "test-coverage-analyzer",
                "api-contract",
                "data-model",
                "service-layer",
                "component-scaffold",
                "auto-test-generator",
                "contract-test-generator",
                "generated-code-aggregator",
                "self-improving-test-designer",
                "adversarial-tester",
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
                "strategic-initiative-planner",
                "test-case-reviewer",
                "test-quality-gate"
        );
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
