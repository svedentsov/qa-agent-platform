package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.RouteProviderSupport.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.*;

/** J1: требования, риски, черновики тестов, проверка и согласованная публикация. */
@Component
public final class RequirementsToTestsRouteProvider implements WorkspaceRouteProvider {
    private static final RouteDefinition DEFINITION = createDefinition();

    @Override
    public WorkspaceJourney journey() {
        return WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS;
    }

    @Override
    public RouteDefinition definition() {
        return DEFINITION;
    }

    private static RouteDefinition createDefinition() {
        RequiredEvidence requirements = evidence("j1.requirement-set", "Нормализованный набор требований и критериев приёмки");
        RequiredEvidence clarifications = evidence("j1.clarification-decision", "Решение об уточнении неоднозначных требований");
        RequiredEvidence risks = evidence("j1.risk-model", "Риски и приоритеты тестирования");
        RequiredEvidence coverage = evidence("j1.coverage-matrix", "Связи требований и рисков с черновиками тестов");
        RequiredEvidence changeSet = evidence("j1.test-case-change-set", "Версионированный набор изменений тест-кейсов");
        RequiredEvidence review = evidence("j1.review-and-dedup", "Проверка качества и кандидаты в дубли");
        RequiredEvidence receipt = evidence("j1.tms-publish-receipt", "Квитанция согласованной идемпотентной публикации в TMS");
        List<RouteStepDefinition> steps = List.of(
            step("requirements-and-clarification", null, "tms-chat", AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                "Требования и уточнения", "Фиксирует область, критерии приёмки и не продолжает при существенной неоднозначности.",
                REQUIREMENT_ANALYSIS, requirements, clarifications),
            step("risk-model", "requirements-and-clarification", "test-coverage-analyzer", AgentTaskWorkspaceRouteRole.WORKER,
                "Модель рисков", "Определяет риски и ожидаемую глубину покрытия до генерации тестов.",
                RISK_MODEL, risks),
            step("draft-and-coverage", "risk-model", "test-case-draft-generator", AgentTaskWorkspaceRouteRole.WORKER,
                "Черновики и покрытие", "Готовит черновики без публикации и объяснимую матрицу покрытия.",
                TEST_DRAFT, coverage, changeSet),
            step("review-and-dedup", "draft-and-coverage", "test-case-reviewer", AgentTaskWorkspaceRouteRole.REVIEWER,
                "Проверка и дубли", "Проверяет тестируемость, полноту и смысловые дубли по проекту.",
                TEST_REVIEW, review),
            step("approved-tms-publication", "review-and-dedup", "test-quality-gate", AgentTaskWorkspaceRouteRole.GATE,
                "Согласованная публикация", "Разрешает публикацию только по актуальному согласованию и проверяемой квитанции.",
                TMS_PUBLISH, receipt)
        );
        return new RouteDefinition(
            1, "workspace.j1.requirements-to-tests", 1, WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
            "Маршрут от требований к тест-кейсам",
            "Требования → уточнения → риски → черновики → проверка → согласованная публикация.",
            0.94, steps, gate(true, true, requirements, risks, coverage, changeSet, review, receipt),
            List.of(new AgentTaskWorkspaceRouteAlternative(
                "j1-preview-only", "Только проверяемый черновик", "Формирует набор изменений без публикации в TMS.",
                List.of("tms-chat", "test-case-draft-generator", "test-case-reviewer")
            )),
            new RouteOutcomeDescriptor(
                List.of("Набор требований", "Модель рисков", "Матрица покрытия", "Набор изменений тест-кейсов"),
                "Публикация в TMS не считается выполненной без согласования и квитанции.",
                List.of("Каждый опубликованный тест связан с конкретным требованием или риском.")
            )
        );
    }
}
