package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteAlternative;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import com.svedentsov.qa.orchestration.runtime.workspace.RouteOutcomeDescriptor;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.route.RouteProviderSupport.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities.*;

/** J5: OpenAPI, правила доступа, негативные проверки и контролируемая песочница. */
@Component
public final class SecurityReviewRouteProvider implements WorkspaceRouteProvider {
    private static final RouteDefinition DEFINITION = createDefinition();

    @Override
    public WorkspaceJourney journey() {
        return WorkspaceJourney.J5_SECURITY_REVIEW;
    }

    @Override
    public RouteDefinition definition() {
        return DEFINITION;
    }

    private static RouteDefinition createDefinition() {
        RequiredEvidence contract = evidence("j5.api-contract-snapshot", "Проверенный снимок OpenAPI с происхождением внешних ссылок");
        RequiredEvidence rules = evidence("j5.authorization-rules", "Нормализованные правила доступа с происхождением и уверенностью");
        RequiredEvidence tests = evidence("j5.security-test-model", "Негативные и IDOR-проверки с ограниченной областью");
        RequiredEvidence receipt = evidence("j5.security-sandbox-receipt", "Квитанция запуска в разрешённой песочнице");
        RequiredEvidence findings = evidence("j5.security-findings", "Гипотезы и подтверждённые находки с доказательствами");
        List<RouteStepDefinition> steps = List.of(
            step("openapi-snapshot", null, "contract-test-generator", AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                "Снимок API-контракта", "Загружает только разрешённые источники и не подменяет ошибку демонстрационными данными.",
                OPENAPI_READ, contract),
            step("authorization-rules", "openapi-snapshot", "rbac-extractor", AgentTaskWorkspaceRouteRole.WORKER,
                "Правила доступа", "Извлекает субъект, действие, ресурс, эффект, условия и происхождение правила.",
                RBAC_EXTRACT, rules),
            step("negative-security-tests", "authorization-rules", "auth-test-builder", AgentTaskWorkspaceRouteRole.WORKER,
                "Негативные проверки", "Готовит проверки отказа и IDOR, не расширяя разрешённую область.",
                SECURITY_TESTS, tests),
            step("sandbox-verification", "negative-security-tests", "fuzzing-test-generator", AgentTaskWorkspaceRouteRole.GATE,
                "Проверка в песочнице", "Подтверждает находку только после контролируемого запуска и проверенной квитанции.",
                SECURITY_SANDBOX, receipt, findings)
        );
        return new RouteDefinition(
            1, "workspace.j5.security-review", 1, WorkspaceJourney.J5_SECURITY_REVIEW,
            "Маршрут проверки OpenAPI и правил доступа",
            "API-контракт → правила RBAC/ACL → негативные проверки → безопасный запуск → находки.",
            0.95, steps, gate(true, true, contract, rules, tests, receipt, findings),
            List.of(new AgentTaskWorkspaceRouteAlternative(
                "j5-model-only", "Модель безопасности без запуска", "Останавливается после правил и предварительных проверок.",
                List.of("contract-test-generator", "rbac-extractor", "auth-test-builder")
            )),
            new RouteOutcomeDescriptor(
                List.of("Снимок OpenAPI", "Модель правил доступа", "Негативные проверки", "Классифицированные находки"),
                "Непроверенная гипотеза не публикуется как подтверждённая уязвимость.",
                List.of("Подтверждённая находка содержит квитанцию разрешённой песочницы.")
            )
        );
    }
}
