package com.svedentsov.qa.orchestration.config;

import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.LlmProvider;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Workflow Properties, используемый в контуре настроек агентского workflow.
 */
@ConfigurationProperties(prefix = "app.agent-workflow")
@Getter
@Setter
public class AgentWorkflowProperties {

    private boolean enabled = true;
    private boolean emitTrace = true;
    private boolean routeAgentModeFirst = false;
    private boolean runtimeLoopEnabled = true;
    private boolean runtimeModelPlannerEnabled = true;
    private boolean trajectoryEnabled = true;
    private boolean progressiveDisclosureEnabled = false;
    private boolean controlPlaneEnabled = true;
    private boolean strictSideEffectPreflight = true;
    private boolean rolloutWarningsEnabled = true;
    private boolean runtimeModesEnabled = true;
    private boolean runtimeModesCustomConfigEnabled = false;
    private boolean runtimeModesCustomConfigAllowScopeExpansion = false;
    private boolean runtimeModesStrictEnforcement = true;
    private String runtimeModesConfigLocation = "";
    private boolean taskWorkspacesEnabled = true;
    private boolean taskWorkspacesGitOperationsEnabled = true;
    private boolean taskWorkspacesMergeEnabled = false;
    private boolean taskWorkspacesCleanupEnabled = true;
    private String taskWorkspacesRoot = ".agent-worktrees";
    private String taskWorkspacesAllowedRepositoryRoots = "";
    private ModelCapability runtimePlannerCapability = ModelCapability.FAST_RELIABLE;
    private LlmProvider runtimePlannerProvider = LlmProvider.OLLAMA;
    private String runtimePlannerModelName;
    private boolean runtimePlannerProviderToolsEnabled = false;
    private boolean runtimePlannerProviderStatefulContinuationEnabled = true;
    private int runtimeMaxIterations = 5;
    private int runtimeMaxAgentCalls = 5;
    private int runtimeMaxDurationSeconds = 120;
    private int runtimeMaxEstimatedTokens = 64_000;
    private String runtimeCostProvider = "runtime-estimate";
    private String runtimeCostCurrency = "USD";
    private double runtimeInputCostPer1kTokens = 0.0;
    private double runtimeOutputCostPer1kTokens = 0.0;
    private double runtimeMaxEstimatedCost = 0.0;
    private Map<String, RuntimeModelPricing> runtimeModelPricing = new LinkedHashMap<>();
    private int availabilityCacheTtlSeconds = 30;

    /**
     * Описывает вложенный компонент Runtime Model Pricing, используемый в контуре настроек агентского workflow.
     */
    @Getter
    @Setter
    public static class RuntimeModelPricing {

        private String provider;
        private String modelName;
        private String currency;
        private double inputCostPer1kTokens = -1.0;
        private double outputCostPer1kTokens = -1.0;
        private double maxEstimatedCost = -1.0;
    }
}
