package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная модель решения о чувствительном пути для происхождения подтверждения.
 *
 * <p>Модель не сохраняет сам путь в выходной карте: она фиксирует только факт обнаружения
 * чувствительного пути и необходимость ручного подтверждения, чтобы не протащить секретный
 * файловый контекст в интерфейс или трассу.</p>
 */
record AgentRuntimeSensitivePathDecisionDetails(String path) {

    static AgentRuntimeSensitivePathDecisionDetails from(AgentRuntimeDecision decision) {
        return new AgentRuntimeSensitivePathDecisionDetails(AgentRuntimeApprovalContextValues.firstNonBlank(
                AgentRuntimeApprovalContextValues.argument(decision, "path"),
                AgentRuntimeApprovalContextValues.argument(decision, "filePath"),
                AgentRuntimeApprovalContextValues.argument(decision, "targetPath"),
                AgentRuntimeApprovalContextValues.argument(decision, "absolutePath"),
                AgentRuntimeApprovalContextValues.argument(decision, "sourcePath")
        ));
    }

    Map<String, Object> toMap() {
        boolean sensitive = isSensitivePath(path);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("pathProvided", path != null);
        details.put("sensitivePathDetected", sensitive);
        details.put("autoApprovalAllowed", !sensitive);
        details.put("autoApprovalBypassed", sensitive);
        details.put("pathRedacted", path != null);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private boolean isSensitivePath(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.replace('\\', '/').toLowerCase();
        return normalized.contains("/.ssh/")
                || normalized.endsWith("/.env")
                || normalized.contains("/secrets/")
                || normalized.contains("/credentials/")
                || normalized.contains("id_rsa")
                || normalized.contains("id_dsa")
                || normalized.contains("application-prod")
                || normalized.contains("private-key");
    }
}
