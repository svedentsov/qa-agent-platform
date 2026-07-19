package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.RouteProviderSupport.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.*;

/** J3: результаты прогона, кластер падений, дефект и отдельный повторный прогон. */
@Component
public final class FailureTriageRouteProvider implements WorkspaceRouteProvider {
    private static final RouteDefinition DEFINITION = createDefinition();

    @Override
    public WorkspaceJourney journey() {
        return WorkspaceJourney.J3_FAILURE_TRIAGE;
    }

    @Override
    public RouteDefinition definition() {
        return DEFINITION;
    }

    private static RouteDefinition createDefinition() {
        RequiredEvidence run = evidence("j3.normalized-run", "Нормализованные результаты исходного прогона");
        RequiredEvidence cluster = evidence("j3.failure-clusters", "Кластеры падений и оценка нестабильности");
        RequiredEvidence cause = evidence("j3.root-cause", "Подтверждённая причина либо явно помеченная гипотеза");
        RequiredEvidence defect = evidence("j3.defect-receipt", "Квитанция согласованного создания дефекта");
        RequiredEvidence retest = evidence("j3.retest-receipt", "Квитанция отдельного повторного прогона после исправления");
        List<RouteStepDefinition> steps = List.of(
            step("normalize-run", null, "test-run-analytics", AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                "Результаты прогона", "Фиксирует исходный прогон и не подменяет отсутствующие результаты догадками.",
                RUN_RESULTS, run),
            step("cluster-and-flaky", "normalize-run", "flakiness-tracker", AgentTaskWorkspaceRouteRole.WORKER,
                "Кластеры и нестабильность", "Группирует одинаковые симптомы и отделяет нестабильные тесты от дефектов продукта.",
                FAILURE_CLUSTER, cluster),
            step("root-cause", "cluster-and-flaky", "root-cause-analyzer", AgentTaskWorkspaceRouteRole.REVIEWER,
                "Причина и воспроизведение", "Разделяет подтверждённые факты и гипотезы, связывает их с доказательствами.",
                ROOT_CAUSE, cause),
            step("approved-defect", "root-cause", "agent-jira-integration", AgentTaskWorkspaceRouteRole.GATE,
                "Согласованный дефект", "Не заявляет внешнее создание без согласования и квитанции Jira.",
                DEFECT_CREATE, defect),
            step("verified-retest", "approved-defect", "agent-cicd-integration", AgentTaskWorkspaceRouteRole.GATE,
                "Проверенный ретест", "Связывает дефект и исправление с отдельным более новым прогоном.",
                RETEST_RUN, retest)
        );
        return new RouteDefinition(
            1, "workspace.j3.failure-triage", 1, WorkspaceJourney.J3_FAILURE_TRIAGE,
            "Маршрут разбора падения и ретеста",
            "Прогон → кластеры → нестабильность → причина → дефект → отдельный ретест.",
            0.95, steps, gate(true, true, run, cluster, cause, defect, retest),
            List.of(new AgentTaskWorkspaceRouteAlternative(
                "j3-readonly-triage", "Разбор без создания дефекта", "Сохраняет кластеры и гипотезы без внешних изменений.",
                List.of("test-run-analytics", "flakiness-tracker", "root-cause-analyzer")
            )),
            new RouteOutcomeDescriptor(
                List.of("Кластеры падений", "Оценка нестабильности", "Причина или гипотеза", "Связанный ретест"),
                "Локальная заглушка и текстовое сообщение не являются квитанцией создания дефекта или ретеста.",
                List.of("Ретест ссылается на отдельный прогон, исправление и исходный дефект.")
            )
        );
    }
}
