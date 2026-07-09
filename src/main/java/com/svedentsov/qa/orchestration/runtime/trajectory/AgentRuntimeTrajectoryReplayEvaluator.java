package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Проверяет persisted replay/eval артефакты траектории без доступа к БД и HTTP API.
 */
final class AgentRuntimeTrajectoryReplayEvaluator {

    private final AgentRuntimeTrajectoryRedactor redactor = new AgentRuntimeTrajectoryRedactor();

    AgentRuntimeTrajectoryService.ReplayEvalResult evaluate(
            AgentRuntimeTrajectory trajectory,
            List<Map<String, Object>> trace,
            Map<String, Object> replay,
            Map<String, Object> eval
    ) {
        List<Map<String, Object>> safeTrace = trace == null ? List.of() : trace;
        Map<String, Object> safeReplay = replay == null ? Map.of() : replay;
        Map<String, Object> safeEval = eval == null ? Map.of() : eval;
        List<String> checks = new ArrayList<>();
        List<String> failures = new ArrayList<>();

        check("трасса присутствует", !safeTrace.isEmpty(), checks, failures);
        check("количество событий трассы совпадает с траекторией", safeTrace.size() == trajectory.getEventCount(), checks, failures);
        check("схема фикстуры повтора поддерживается", "agent-runtime-trajectory-v1".equals(stringValue(safeReplay.get("schema"))), checks, failures);
        check("схема сводки оценки поддерживается", "agent-runtime-eval-summary-v1".equals(stringValue(safeEval.get("schema"))), checks, failures);
        check("статус повтора совпадает с траекторией", Objects.equals(stringValue(safeReplay.get("status")), trajectory.getStatus()), checks, failures);
        check("статус оценки совпадает с траекторией", Objects.equals(stringValue(safeEval.get("status")), trajectory.getStatus()), checks, failures);
        check("финальное событие повтора совпадает с траекторией", Objects.equals(stringValue(safeReplay.get("finalEvent")), trajectory.getFinalEvent()), checks, failures);
        check("финальное событие оценки совпадает с траекторией", Objects.equals(stringValue(safeEval.get("finalEvent")), trajectory.getFinalEvent()), checks, failures);
        check("количество событий оценки совпадает с траекторией", intValue(safeEval.get("eventCount")) == trajectory.getEventCount(), checks, failures);
        check("ожидаемый статус повтора совпадает с траекторией", Objects.equals(stringValue(safeReplay.get("expectedStatus")), trajectory.getStatus()), checks, failures);
        check("ожидаемое финальное событие повтора совпадает с траекторией", Objects.equals(stringValue(safeReplay.get("expectedFinalEvent")), trajectory.getFinalEvent()), checks, failures);
        check("ожидаемое количество событий повтора совпадает с траекторией", intValue(safeReplay.get("expectedEventCount")) == trajectory.getEventCount(), checks, failures);
        check("фикстура повтора готова", Boolean.TRUE.equals(safeReplay.get("replayReady")), checks, failures);
        check("фикстура оценки готова", Boolean.TRUE.equals(safeEval.get("replayReady")), checks, failures);
        check("тип фикстуры повтора указан", stringValue(safeReplay.get("fixtureType")) != null && !stringValue(safeReplay.get("fixtureType")).isBlank(), checks, failures);
        check("фикстура повтора не хранит сырой контент", Boolean.FALSE.equals(safeReplay.get("contentStored")), checks, failures);
        check("сводка оценки помечена как скрытая", Boolean.TRUE.equals(safeEval.get("redacted")), checks, failures);
        check("ссылки контекста для повтора не хранят сырой контент", Boolean.FALSE.equals(safeReplay.get("contextReferencesRawContentIncluded")), checks, failures);
        check("свежесть доказательств доступна для оценки", safeEval.get("agentVerificationEvidence") instanceof Map<?, ?>, checks, failures);
        String sensitiveValueSample = redactor.sensitiveValueSample(safeTrace, safeReplay, safeEval);
        check("сохраненные артефакты не содержат очевидных секретов"
                + (sensitiveValueSample == null ? "" : ": " + sensitiveValueSample), sensitiveValueSample == null, checks, failures);

        Object eventNames = safeReplay.get("eventNames");
        if (eventNames instanceof Collection<?> names) {
            check("названия событий повтора совпадают с размером трассы", names.size() == safeTrace.size(), checks, failures);
        } else {
            failures.add("названия событий повтора отсутствуют");
        }

        Object assertions = safeReplay.get("regressionAssertions");
        if (assertions instanceof Collection<?> assertionItems) {
            check("регрессионные проверки присутствуют", assertionItems.size() >= 4, checks, failures);
        } else {
            failures.add("регрессионные проверки отсутствуют");
        }

        if (isNonCompleted(trajectory.getStatus())) {
            check("незавершенная траектория содержит сигналы сбоя", safeReplay.get("failureSignals") instanceof Map<?, ?>, checks, failures);
            check("незавершенная траектория имеет неуспешный тип фикстуры", !"successful-turn".equals(stringValue(safeReplay.get("fixtureType"))), checks, failures);
        }

        Map<String, Object> summary = AgentRuntimeTrajectoryReplayEvaluationSummary
                .from(trajectory, safeReplay, safeEval)
                .toMap();
        boolean passed = failures.isEmpty();
        return new AgentRuntimeTrajectoryService.ReplayEvalResult(
                trajectory.getId(),
                trajectory.getSessionId(),
                trajectory.getAssistantMessageId(),
                trajectory.getStatus(),
                passed,
                passed,
                checks,
                failures,
                summary,
                Instant.now()
        );
    }

    private void check(String label, boolean passed, List<String> checks, List<String> failures) {
        if (passed) {
            checks.add(label);
        } else {
            failures.add(label);
        }
    }

    private boolean isNonCompleted(String status) {
        return status != null && !"COMPLETED".equals(status);
    }

    private int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return Integer.MIN_VALUE;
            }
        }
        return Integer.MIN_VALUE;
    }

    private String stringValue(Object value) {
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
    }
}
