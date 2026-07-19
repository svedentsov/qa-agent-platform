package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

@Component
public final class QaIntentCatalog {

    private final Map<QaIntent, Definition> definitions = definitions();

    public List<IntentOption> options() {
        return List.of(QaIntent.values()).stream()
            .map(this::definition)
            .map(item -> new IntentOption(
                item.intent(), item.journeyCode(), item.title(), item.description(),
                item.risk(), item.requiredContext()
            ))
            .toList();
    }

    Definition definition(QaIntent intent) {
        Definition result = definitions.get(intent);
        if (result == null) {
            throw new IllegalArgumentException("QA_INTENT_NOT_SUPPORTED");
        }
        return result;
    }

    private Map<QaIntent, Definition> definitions() {
        Map<QaIntent, Definition> result = new EnumMap<>(QaIntent.class);
        result.put(QaIntent.J1_REQUIREMENTS_TO_TESTS, new Definition(
            QaIntent.J1_REQUIREMENTS_TO_TESTS,
            "J1",
            "Спроектировать тестирование по требованиям",
            "Проверить требования, риски, полноту набора тестов и подготовить проверяемые изменения.",
            ActionRisk.CONTROLLED_CHANGE,
            List.of(ContextKind.REQUIREMENT_SNAPSHOT),
            List.of(
                step("J1-1", "Проверить требования", "Зафиксировать версию, полноту и противоречия требований.", StepEffect.READ_ONLY, false, ContextKind.REQUIREMENT_SNAPSHOT),
                step("J1-2", "Составить тестовый набор", "Построить риск-ориентированные случаи и проверить повторы.", StepEffect.CREATES_ARTIFACT, false, ContextKind.REQUIREMENT_SNAPSHOT),
                step("J1-3", "Подготовить публикацию", "Показать изменения до отдельного подтверждения публикации.", StepEffect.EXTERNAL_CHANGE, true, ContextKind.REQUIREMENT_SNAPSHOT)
            )
        ));
        result.put(QaIntent.J2_CHANGE_TO_REGRESSION, new Definition(
            QaIntent.J2_CHANGE_TO_REGRESSION,
            "J2",
            "Проверить изменение и выбрать регрессию",
            "Определить влияние изменения, затронутые проверки и приоритетный набор регрессии.",
            ActionRisk.CONTROLLED_CHANGE,
            List.of(ContextKind.CHANGE_SET),
            List.of(
                step("J2-1", "Проверить изменение", "Зафиксировать точный диапазон изменений и его происхождение.", StepEffect.READ_ONLY, false, ContextKind.CHANGE_SET),
                step("J2-2", "Выбрать регрессию", "Построить объяснимый список затронутых проверок.", StepEffect.CREATES_ARTIFACT, false, ContextKind.CHANGE_SET),
                step("J2-3", "Запустить выбранный набор", "Передать точный набор в систему непрерывной проверки.", StepEffect.EXTERNAL_CHANGE, true, ContextKind.CHANGE_SET)
            )
        ));
        result.put(QaIntent.J3_FAILURE_TO_DEFECT, new Definition(
            QaIntent.J3_FAILURE_TO_DEFECT,
            "J3",
            "Разобрать падение, дефект и ретест",
            "Разделить нестабильность и дефект, найти причину и связать повторный прогон с исправлением.",
            ActionRisk.CONTROLLED_CHANGE,
            List.of(ContextKind.TEST_RUN_RECEIPT),
            List.of(
                step("J3-1", "Проверить результаты прогона", "Принять только официальную квитанцию настоящего прогона.", StepEffect.READ_ONLY, false, ContextKind.TEST_RUN_RECEIPT),
                step("J3-2", "Разобрать причину", "Сгруппировать падения и отделить подтверждённое от гипотез.", StepEffect.CREATES_ARTIFACT, false, ContextKind.TEST_RUN_RECEIPT),
                step("J3-3", "Оформить дефект и ретест", "Создать дефект и отдельный повторный запуск только после подтверждения.", StepEffect.EXTERNAL_CHANGE, true, ContextKind.TEST_RUN_RECEIPT)
            )
        ));
        result.put(QaIntent.J4_EXPLORATORY_UI, new Definition(
            QaIntent.J4_EXPLORATORY_UI,
            "J4",
            "Провести исследовательскую UI-проверку",
            "Согласовать границы, выполнить изолированный браузерный сеанс и собрать очищенные доказательства.",
            ActionRisk.DANGEROUS,
            List.of(ContextKind.EXPLORATION_CHARTER, ContextKind.ALLOWED_ENVIRONMENT),
            List.of(
                step("J4-1", "Проверить исследовательский план", "Зафиксировать цель, адреса, данные и условия остановки.", StepEffect.READ_ONLY, false, ContextKind.EXPLORATION_CHARTER, ContextKind.ALLOWED_ENVIRONMENT),
                step("J4-2", "Выполнить изолированный сеанс", "Открыть браузер только в разрешённой среде и в заданных границах.", StepEffect.ATTACK_LIKE, true, ContextKind.EXPLORATION_CHARTER, ContextKind.ALLOWED_ENVIRONMENT),
                step("J4-3", "Проверить находки", "Связать находки с очищенными снимками, сетью и консолью.", StepEffect.CREATES_ARTIFACT, false, ContextKind.EXPLORATION_CHARTER)
            )
        ));
        result.put(QaIntent.J5_API_ACCESS_SECURITY, new Definition(
            QaIntent.J5_API_ACCESS_SECURITY,
            "J5",
            "Проверить API и права доступа",
            "Проверить контракт, роли, отрицательные случаи и IDOR в явно разрешённой песочнице.",
            ActionRisk.DANGEROUS,
            List.of(
                ContextKind.OPENAPI_SNAPSHOT,
                ContextKind.CODE_SNAPSHOT,
                ContextKind.ACCESS_POLICY,
                ContextKind.ALLOWED_ENVIRONMENT
            ),
            List.of(
                step("J5-1", "Сверить API и правила доступа", "Зафиксировать версии спецификации, кода и подтверждённых правил.", StepEffect.READ_ONLY, false, ContextKind.OPENAPI_SNAPSHOT, ContextKind.CODE_SNAPSHOT, ContextKind.ACCESS_POLICY),
                step("J5-2", "Подготовить отрицательные проверки", "Показать схемы, неверные роли, границы и IDOR до запуска.", StepEffect.CREATES_ARTIFACT, false, ContextKind.OPENAPI_SNAPSHOT, ContextKind.ACCESS_POLICY),
                step("J5-3", "Запустить проверки в песочнице", "Выполнить похожие на атаку действия только после точного разрешения.", StepEffect.ATTACK_LIKE, true, ContextKind.ALLOWED_ENVIRONMENT)
            )
        ));
        result.put(QaIntent.J6_SAFE_TEST_DATA, new Definition(
            QaIntent.J6_SAFE_TEST_DATA,
            "J6",
            "Подготовить безопасные тестовые данные",
            "Подготовить синтетические данные; реальные источники доступны только после подключения проверенного безопасного шлюза.",
            ActionRisk.DANGEROUS,
            List.of(ContextKind.DATA_SCHEMA, ContextKind.PRIVACY_POLICY, ContextKind.ALLOWED_ENVIRONMENT),
            List.of(
                step("J6-1", "Проверить схему и приватность", "Зафиксировать ограничения и запрещённые классы данных.", StepEffect.READ_ONLY, false, ContextKind.DATA_SCHEMA, ContextKind.PRIVACY_POLICY),
                step("J6-2", "Показать предварительный набор", "Сформировать воспроизводимый план без записи во внешнюю систему.", StepEffect.CREATES_ARTIFACT, false, ContextKind.DATA_SCHEMA),
                step("J6-3", "Создать и привязать данные", "Записать набор только в разрешённую среду после подтверждения.", StepEffect.EXTERNAL_CHANGE, true, ContextKind.ALLOWED_ENVIRONMENT, ContextKind.PRIVACY_POLICY)
            )
        ));
        result.put(QaIntent.J7_RELEASE_READINESS, new Definition(
            QaIntent.J7_RELEASE_READINESS,
            "J7",
            "Оценить готовность релиза",
            "Проверить свежесть и полноту доказательств, противоречия, исключения и решение ответственного.",
            ActionRisk.CONTROLLED_CHANGE,
            List.of(ContextKind.RELEASE_CANDIDATE, ContextKind.QUALITY_EVIDENCE),
            List.of(
                step("J7-1", "Проверить состав релиза", "Зафиксировать точного кандидата и область решения.", StepEffect.READ_ONLY, false, ContextKind.RELEASE_CANDIDATE),
                step("J7-2", "Собрать доказательства качества", "Проверить свежесть, полноту и противоречия без идеальной оценки по умолчанию.", StepEffect.READ_ONLY, false, ContextKind.QUALITY_EVIDENCE),
                step("J7-3", "Подготовить решение", "Показать воспроизводимое решение до отдельной публикации.", StepEffect.EXTERNAL_CHANGE, true, ContextKind.RELEASE_CANDIDATE, ContextKind.QUALITY_EVIDENCE)
            )
        ));
        return Map.copyOf(result);
    }

    private StepTemplate step(
        String code,
        String title,
        String description,
        StepEffect effect,
        boolean approval,
        ContextKind... context
    ) {
        return new StepTemplate(code, title, description, effect, approval, List.of(context));
    }

    record Definition(
        QaIntent intent,
        String journeyCode,
        String title,
        String description,
        ActionRisk risk,
        List<ContextKind> requiredContext,
        List<StepTemplate> steps
    ) {
        Definition {
            requiredContext = List.copyOf(requiredContext);
            steps = List.copyOf(steps);
        }
    }

    record StepTemplate(
        String code,
        String title,
        String description,
        StepEffect effect,
        boolean requiresApproval,
        List<ContextKind> requiredContext
    ) {
        StepTemplate {
            requiredContext = List.copyOf(requiredContext);
        }
    }
}
