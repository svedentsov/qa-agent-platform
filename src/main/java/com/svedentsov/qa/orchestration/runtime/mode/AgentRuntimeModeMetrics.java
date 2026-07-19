package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Публикует низкокардинальные метрики выбора и применения runtime modes.
 *
 * <p>Recorder намеренно не пишет имена конкретных targets в tags: названия агентов,
 * навыков и конвейеров могут быть пользовательскими и создавать слишком высокую
 * кардинальность. Для аудита конкретного target остается trace, а метрики отвечают
 * на операционные вопросы: какой режим выбран, что скрыто из schema и какие решения
 * заблокированы executor-границей.</p>
 */
@Component
public class AgentRuntimeModeMetrics {

    private static final AgentRuntimeModeMetrics NOOP = new AgentRuntimeModeMetrics(null);
    private static final String UNKNOWN = "unknown";
    private static final Set<String> BUILT_IN_MODES = Set.of(
            AgentRuntimeModeRegistry.CHAT_READONLY,
            AgentRuntimeModeRegistry.AGENT_DEFAULT,
            AgentRuntimeModeRegistry.ARCHITECT_PLAN,
            AgentRuntimeModeRegistry.TMS_WORKER,
            AgentRuntimeModeRegistry.SECURITY_REVIEW,
            AgentRuntimeModeRegistry.CI_CD_SAFE,
            AgentRuntimeModeRegistry.WEBHOOK_SAFE,
            AgentRuntimeModeRegistry.TASK_WORKER,
            AgentRuntimeModeRegistry.POST_RUN_REVIEWER
    );
    private static final Set<String> DENIAL_REASONS = Set.of(
            "DECISION_TYPE_NOT_ALLOWED", "DELEGATION_DISABLED", "PIPELINE_NOT_ALLOWED",
            "MEMORY_PROPOSAL_NOT_ALLOWED", "SKILL_PROPOSAL_NOT_ALLOWED",
            "TARGET_NOT_AVAILABLE_IN_MODE_CATALOG"
    );
    private final MeterRegistry meterRegistry;

    public static AgentRuntimeModeMetrics noop() {
        return NOOP;
    }

    AgentRuntimeModeMetrics() {
        this(null);
    }

    @Autowired
    public AgentRuntimeModeMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordSelected(AgentRuntimeModeResolution resolution) {
        if (meterRegistry == null || resolution == null || resolution.effectiveMode() == null) {
            return;
        }
        AgentRuntimeModeSpec mode = resolution.effectiveMode();
        counter(
            "agent_runtime_mode_selected_total",
            "mode", boundedMode(mode.id()),
            "source", resolution.selectedBy().name(),
            "profile", mode.compatibilityProfile().name(),
            "strict", Boolean.toString(resolution.strictEnforcement()),
            "fallback", resolution.fallbackReason().isBlank() ? "no" : "yes"
        ).increment();
    }

    public void recordDenied(
        AgentRuntimeModeSpec mode,
        AgentRuntimeDecisionType decisionType,
        String reason
    ) {
        if (meterRegistry == null) {
            return;
        }
        counter(
            "agent_runtime_mode_denied_total",
            "mode", modeId(mode),
            "decision", decision(decisionType),
            "reason", boundedReason(reason)
        ).increment();
    }

    public void recordApprovalRequired(
        AgentRuntimeModeSpec mode,
        String capabilityType,
        AgentRuntimeDecisionType decisionType
    ) {
        if (meterRegistry == null) {
            return;
        }
        counter(
            "agent_runtime_mode_approval_required_total",
            "mode", modeId(mode),
            "decision", decision(decisionType),
            "capabilityType", boundedCapabilityType(capabilityType)
        ).increment();
    }

    public void recordSchemaTarget(
        AgentRuntimeModeSpec mode,
        AgentRuntimeDecisionType decisionType,
        boolean exposed
    ) {
        if (meterRegistry == null) {
            return;
        }
        counter(
            "agent_runtime_mode_schema_targets",
            "mode", modeId(mode),
            "decision", decision(decisionType),
            "status", exposed ? "exposed" : "hidden"
        ).increment();
    }

    private Counter counter(String name, String... tags) {
        return Counter.builder(name).tags(tags).register(meterRegistry);
    }

    private String modeId(AgentRuntimeModeSpec mode) {
        return mode == null ? "none" : boundedMode(mode.id());
    }

    private String decision(AgentRuntimeDecisionType decisionType) {
        return decisionType == null ? UNKNOWN : decisionType.name();
    }

    private String boundedCapabilityType(String value) {
        if (value == null || value.isBlank()) {
            return UNKNOWN;
        }
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        return ModeCapabilityPolicy.allTypes().contains(normalized) ? normalized : UNKNOWN;
    }

    private String boundedMode(String value) {
        if (value == null || value.isBlank()) return "none";
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        return BUILT_IN_MODES.contains(normalized) ? normalized : "custom";
    }

    private String boundedReason(String value) {
        if (value == null || value.isBlank()) return "none";
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        return DENIAL_REASONS.contains(normalized) ? normalized : "other";
    }
}
