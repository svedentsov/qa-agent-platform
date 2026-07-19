package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.RouteProviderSupport.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.*;

/** J2: изменение кода, оценка влияния, регрессионный набор и подтверждённый запуск. */
@Component
public final class ImpactRegressionRouteProvider implements WorkspaceRouteProvider {
    private static final RouteDefinition DEFINITION = createDefinition();

    @Override
    public WorkspaceJourney journey() {
        return WorkspaceJourney.J2_IMPACT_REGRESSION;
    }

    @Override
    public RouteDefinition definition() {
        return DEFINITION;
    }

    private static RouteDefinition createDefinition() {
        RequiredEvidence diff = evidence("j2.resolved-diff", "Зафиксированная разница версий с исходными ссылками");
        RequiredEvidence impact = evidence("j2.change-impact", "Компоненты, контракты и требования, затронутые изменением");
        RequiredEvidence affected = evidence("j2.affected-test-set", "Тесты с причиной выбора, оценкой и неизвестными областями");
        RequiredEvidence plan = evidence("j2.regression-plan", "Приоритизированный набор регрессии и пробелы покрытия");
        RequiredEvidence receipt = evidence("j2.ci-run-receipt", "Квитанция фактического запуска набора в CI");
        List<RouteStepDefinition> steps = List.of(
            step("resolve-diff", null, "git-inspector", AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                "Разница версий", "Фиксирует базовую и целевую версии; отсутствие разницы не превращает в нулевое влияние.",
                DIFF_READ, diff),
            step("analyze-impact", "resolve-diff", "impact-analyzer", AgentTaskWorkspaceRouteRole.WORKER,
                "Анализ влияния", "Использует код, зависимости, контракты и связи требований; отдельно отмечает неизвестные области.",
                IMPACT_ANALYSIS, impact, affected),
            step("build-regression-plan", "analyze-impact", "test-suite-optimizer", AgentTaskWorkspaceRouteRole.REVIEWER,
                "Регрессионный набор", "Приоритизирует затронутые тесты и не сужает набор при низкой уверенности.",
                REGRESSION_PLAN, plan),
            step("approved-ci-run", "build-regression-plan", "agent-cicd-integration", AgentTaskWorkspaceRouteRole.GATE,
                "Согласованный запуск", "Запуск считается состоявшимся только по квитанции внешней системы.",
                CI_RUN, receipt)
        );
        return new RouteDefinition(
            1, "workspace.j2.impact-regression", 1, WorkspaceJourney.J2_IMPACT_REGRESSION,
            "Маршрут анализа влияния и регрессии",
            "Разница версий → влияние → затронутые тесты → приоритетный набор → квитанция CI.",
            0.93, steps, gate(true, true, diff, impact, affected, plan, receipt),
            List.of(new AgentTaskWorkspaceRouteAlternative(
                "j2-plan-only", "Регрессионный план без запуска", "Останавливается до внешнего запуска и сохраняет причины выбора.",
                List.of("git-inspector", "impact-analyzer", "test-suite-optimizer")
            )),
            new RouteOutcomeDescriptor(
                List.of("Оценка влияния", "Затронутые тесты", "Регрессионный план", "Пробелы покрытия"),
                "Ноль найденных тестов при неполных данных означает NOT_EVALUATED, а не отсутствие влияния.",
                List.of("Каждый выбранный тест имеет объяснимую причину и ссылку на снимок изменения.")
            )
        );
    }
}
