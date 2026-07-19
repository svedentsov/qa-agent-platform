package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.RouteProviderSupport.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.*;

/** J4: исследовательская проверка интерфейса с ограниченной браузерной сессией. */
@Component
public final class ExploratoryUiRouteProvider implements WorkspaceRouteProvider {
    private static final RouteDefinition DEFINITION = createDefinition();

    @Override
    public WorkspaceJourney journey() {
        return WorkspaceJourney.J4_EXPLORATORY_UI;
    }

    @Override
    public RouteDefinition definition() {
        return DEFINITION;
    }

    private static RouteDefinition createDefinition() {
        RequiredEvidence charter = evidence("j4.test-charter", "Цель, разрешённые домены, среда и ограничения исследования");
        RequiredEvidence trace = evidence("j4.browser-action-trace", "Последовательность браузерных действий и проверок");
        RequiredEvidence browserArtifacts = evidence("j4.browser-artifacts", "Скриншоты, HAR и сообщения консоли с контрольными суммами");
        RequiredEvidence audit = evidence("j4.ui-audit", "Проверка доступности и эвристик интерфейса");
        RequiredEvidence findings = evidence("j4.findings", "Находки с воспроизведением и ссылками на доказательства");
        List<RouteStepDefinition> steps = List.of(
            step("exploratory-charter", null, "hierarchical-checklist-builder", AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                "Хартия исследования", "Фиксирует цель, разрешённую среду, домены, данные и опасные действия до открытия браузера.",
                EXPLORATORY_CHARTER, charter),
            step("browser-session", "exploratory-charter", "user-behavior-simulator", AgentTaskWorkspaceRouteRole.WORKER,
                "Браузерная сессия", "Выполняет только разрешённые действия и сохраняет очищенную трассу; команда finish не доказывает успех.",
                BROWSER_SESSION, trace, browserArtifacts),
            step("accessibility-and-ux", "browser-session", "accessibility-auditor", AgentTaskWorkspaceRouteRole.WORKER,
                "Доступность и удобство", "Проверяет доступность и понятность по фактическому состоянию интерфейса.",
                UI_AUDIT, audit),
            step("finding-review", "accessibility-and-ux", "test-case-reviewer", AgentTaskWorkspaceRouteRole.REVIEWER,
                "Проверка находок", "Не принимает находку без воспроизведения и неизменяемого браузерного доказательства.",
                FINDING_REVIEW, findings)
        );
        return new RouteDefinition(
            1, "workspace.j4.exploratory-ui", 1, WorkspaceJourney.J4_EXPLORATORY_UI,
            "Маршрут исследовательской проверки интерфейса",
            "Хартия → ограниченная браузерная сессия → материалы → проверка доступности → находки.",
            0.92, steps, gate(true, true, charter, trace, browserArtifacts, audit, findings),
            List.of(new AgentTaskWorkspaceRouteAlternative(
                "j4-charter-only", "Хартия без браузера", "Готовит безопасный план, если среда или разрешения не подтверждены.",
                List.of("hierarchical-checklist-builder")
            )),
            new RouteOutcomeDescriptor(
                List.of("Хартия исследования", "Трасса действий", "Материалы браузера", "Воспроизводимые находки"),
                "Выход за разрешённый домен, работа с PII и опасное действие блокируются до отдельного согласования.",
                List.of("Каждая находка имеет скриншот или сетевое доказательство с контрольной суммой.")
            )
        );
    }
}
