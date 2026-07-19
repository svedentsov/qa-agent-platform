package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.RouteProviderSupport.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.*;

/** J7: неизменяемый пакет доказательств и воспроизводимое решение о выпуске. */
@Component
public final class ReleaseGateRouteProvider implements WorkspaceRouteProvider {
    private static final RouteDefinition DEFINITION = createDefinition();

    @Override
    public WorkspaceJourney journey() {
        return WorkspaceJourney.J7_RELEASE_GATE;
    }

    @Override
    public RouteDefinition definition() {
        return DEFINITION;
    }

    private static RouteDefinition createDefinition() {
        RequiredEvidence scope = evidence("j7.release-scope", "Версия выпуска и обязательные источники доказательств");
        RequiredEvidence snapshot = evidence("j7.evidence-package", "Неизменяемый пакет доказательств с версиями и контрольными суммами");
        RequiredEvidence contradictions = evidence("j7.contradictions-and-waivers", "Противоречия и действующие исключения с областью и сроком");
        RequiredEvidence decision = evidence("j7.release-decision", "Воспроизводимое решение GO, NO_GO, CONDITIONAL или NOT_EVALUATED");
        RequiredEvidence receipt = evidence("j7.gate-publication-receipt", "Квитанция согласованной публикации решения");
        List<RouteStepDefinition> steps = List.of(
            step("release-scope", null, "test-quality-gate", AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                "Область выпуска", "Фиксирует версию, политику и обязательные источники до сбора данных.", RELEASE_EVIDENCE, scope),
            step("evidence-snapshot", "release-scope", "test-run-analytics", AgentTaskWorkspaceRouteRole.WORKER,
                "Пакет доказательств", "Сохраняет значения, знаменатели, время наблюдения, версии и контрольные суммы.", RELEASE_EVIDENCE, snapshot),
            step("contradictions-and-waivers", "evidence-snapshot", "policy-guardian", AgentTaskWorkspaceRouteRole.REVIEWER,
                "Противоречия и исключения", "Блокирует GO при противоречии; учитывает только действующее согласованное исключение.", RELEASE_EVIDENCE, contradictions),
            step("deterministic-decision", "contradictions-and-waivers", "test-quality-gate", AgentTaskWorkspaceRouteRole.GATE,
                "Воспроизводимое решение", "Применяет версионированное правило; текст модели не может заменить результат.", RELEASE_DECISION, decision),
            step("approved-publication", "deterministic-decision", "agent-cicd-integration", AgentTaskWorkspaceRouteRole.GATE,
                "Публикация решения", "Публикует решение только после согласования и сохраняет внешнюю квитанцию.", RELEASE_PUBLISH, receipt)
        );
        return new RouteDefinition(
            1, "workspace.j7.release-gate", 1, WorkspaceJourney.J7_RELEASE_GATE,
            "Маршрут оценки готовности выпуска",
            "Область выпуска → неизменяемые доказательства → противоречия → правило → согласованная публикация.",
            0.97, steps, gate(true, true, scope, snapshot, contradictions, decision, receipt),
            List.of(new AgentTaskWorkspaceRouteAlternative(
                "j7-assessment-only", "Оценка без публикации", "Вычисляет решение и останавливается перед внешним изменением.",
                List.of("test-run-analytics", "policy-guardian", "test-quality-gate")
            )),
            new RouteOutcomeDescriptor(
                List.of("Пакет доказательств", "Противоречия", "Исключения", "Решение о выпуске"),
                "Отсутствующие или устаревшие доказательства дают NOT_EVALUATED, а не условный успех.",
                List.of("Повтор с тем же снимком и версией политики даёт то же решение.")
            )
        );
    }
}
