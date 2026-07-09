package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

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
            "mode", mode.id(),
            "source", resolution.selectedBy().name(),
            "profile", mode.compatibilityProfile().name(),
            "strict", Boolean.toString(resolution.strictEnforcement()),
            "fallback", blankToNone(resolution.fallbackReason())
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
            "reason", blankToNone(reason)
        ).increment();
    }

    public void recordApprovalRequired(
        AgentCapabilityCatalog catalog,
        AgentCapability capability,
        AgentRuntimeDecisionType decisionType
    ) {
        if (meterRegistry == null) {
            return;
        }
        counter(
            "agent_runtime_mode_approval_required_total",
            "mode", modeId(catalog == null ? null : catalog.runtimeMode()),
            "decision", decision(decisionType),
            "capabilityType", capability == null || capability.type() == null ? UNKNOWN : capability.type().name()
        ).increment();
    }

    public void recordSchemaTarget(
        AgentCapabilityCatalog catalog,
        AgentRuntimeDecisionType decisionType,
        boolean exposed
    ) {
        if (meterRegistry == null) {
            return;
        }
        counter(
            "agent_runtime_mode_schema_targets",
            "mode", modeId(catalog == null ? null : catalog.runtimeMode()),
            "decision", decision(decisionType),
            "status", exposed ? "exposed" : "hidden"
        ).increment();
    }

    private Counter counter(String name, String... tags) {
        return Counter.builder(name).tags(tags).register(meterRegistry);
    }

    private String modeId(AgentRuntimeModeSpec mode) {
        return mode == null ? "none" : mode.id();
    }

    private String decision(AgentRuntimeDecisionType decisionType) {
        return decisionType == null ? UNKNOWN : decisionType.name();
    }

    private String blankToNone(String value) {
        return value == null || value.isBlank() ? "none" : value.trim();
    }
}
