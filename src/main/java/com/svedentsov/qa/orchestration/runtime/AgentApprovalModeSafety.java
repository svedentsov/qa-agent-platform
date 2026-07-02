package com.svedentsov.qa.orchestration.runtime;

import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Нормализует запрошенный режим подтверждений в безопасный режим выполнения агентской среды.
 *
 * <p>Неизвестные или пустые значения не отключают подтверждения: они переводятся в ручной режим
 * с предупреждением, чтобы конфигурационная ошибка не стала незаметным автоподтверждением.</p>
 */
@Service
public class AgentApprovalModeSafety {

    private static final Set<String> SUPPORTED_MODES = Set.of("manual", "strict", "disabled");

    public ApprovalModeDecision normalize(String mode) {
        String normalized = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) {
            return new ApprovalModeDecision("manual", true, false, "blank-mode");
        }
        if (SUPPORTED_MODES.contains(normalized)) {
            return new ApprovalModeDecision(normalized, "manual".equals(normalized) || "strict".equals(normalized), false, "supported");
        }
        return new ApprovalModeDecision("manual", true, true, "unknown-mode");
    }

    public Map<String, Object> trace(String mode) {
        ApprovalModeDecision decision = normalize(mode);
        return AgentApprovalModeTraceDetails.from(mode, decision).toMap();
    }

    /**
     * Итог нормализации режима подтверждений для трассы и последующей политики.
     *
     * <p>{@code requiresManualApproval} является главным защитным флагом; {@code warning}
     * показывает, что пользовательский или конфигурационный ввод был небезопасным или неизвестным.</p>
     */
    public record ApprovalModeDecision(
            String effectiveMode,
            boolean requiresManualApproval,
            boolean warning,
            String reason
    ) {
    }
}
