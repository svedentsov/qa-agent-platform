package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.RouteProviderSupport.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.*;

/** J6 v2 follows the authoritative data lifecycle; advisory reports cannot complete it. */
@Component
public final class TestDataRouteProvider implements WorkspaceRouteProvider {
    private static final RouteDefinition DEFINITION = createDefinition();

    @Override
    public WorkspaceJourney journey() {
        return WorkspaceJourney.J6_TEST_DATA;
    }

    @Override
    public RouteDefinition definition() {
        return DEFINITION;
    }

    private static RouteDefinition createDefinition() {
        RequiredEvidence plan = evidence(
            "j6.test-data-plan",
            "Проверенная схема, политика приватности, способ получения, объём и срок хранения");
        RequiredEvidence provision = evidence(
            "j6.provision-receipt",
            "Манифест фактически созданного, проверенного и зашифрованного набора без строк данных");
        RequiredEvidence issuance = evidence(
            "j6.issuance-receipt",
            "Точная привязка к тестам и ограниченная по времени выдача");
        RequiredEvidence cleanup = evidence(
            "j6.cleanup-receipt",
            "Подтверждённое удаление объектов, разрешений, привязок и остаточных копий");
        RequiredEvidence decision = evidence(
            "j6.lifecycle-decision",
            "Итог жизненного цикла, успешный только после доказанного удаления");

        List<RouteStepDefinition> steps = List.of(
            step("test-data-plan", null, "test-data-lifecycle-planner",
                AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                "Проверить план тестовых данных",
                "Повторно читает проверенные схему, политику и среду и фиксирует точный безопасный план.",
                TEST_DATA_PLAN, plan),
            step("test-data-provision", "test-data-plan", "test-data-safe-provisioner",
                AgentTaskWorkspaceRouteRole.WORKER,
                "Подготовить и проверить набор",
                "Создаёт данные в карантине, независимо проверяет схему и приватность и сохраняет только в шифрованном виде.",
                TEST_DATA_PROVISION, provision),
            step("test-data-issue", "test-data-provision", "test-data-restricted-issuer",
                AgentTaskWorkspaceRouteRole.WORKER,
                "Привязать и ограниченно выдать",
                "Проверяет принадлежность тестов и среды, затем создаёт ограниченную сроком выдачу без публикации секрета в оркестратор.",
                TEST_DATA_ISSUE, issuance),
            step("test-data-cleanup", "test-data-issue", "test-data-cleanup-worker",
                AgentTaskWorkspaceRouteRole.WORKER,
                "Удалить набор и остатки",
                "Требует отдельного разрешения, удаляет данные и доступы и выполняет независимую проверку остатков.",
                DATA_CLEANUP, cleanup),
            step("test-data-assess", "test-data-cleanup", "test-data-lifecycle-gate",
                AgentTaskWorkspaceRouteRole.GATE,
                "Проверить полный жизненный цикл",
                "Не выдаёт успешный итог без проверенных документов подготовки, выдачи и фактического удаления.",
                TEST_DATA_ASSESS, decision)
        );

        return new RouteDefinition(
            1,
            "workspace.j6.test-data",
            2,
            WorkspaceJourney.J6_TEST_DATA,
            "Безопасная подготовка тестовых данных",
            "План → подготовка и проверка → ограниченная выдача → удаление → итог.",
            0.98,
            steps,
            gate(true, true, plan, provision, issuance, cleanup, decision),
            List.of(),
            new RouteOutcomeDescriptor(
                List.of("Проверенный план", "Манифест без строк данных", "Ограниченная выдача",
                    "Квитанция удаления", "Итог жизненного цикла"),
                "Реальные данные и удаление требуют отдельных точных разрешений; неизвестный результат блокирует успех.",
                List.of("В оркестратор не попадают строки данных, SQL, пароли, ключи и ссылки доступа."))
        );
    }
}
