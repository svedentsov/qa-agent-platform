package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

@Component
public final class QaAssistantPlanner {

    private final QaIntentCatalog catalog;

    public QaAssistantPlanner(QaIntentCatalog catalog) {
        this.catalog = java.util.Objects.requireNonNull(catalog, "catalog");
    }

    public AssistantPlan plan(
        UUID planId,
        AssistantScope scope,
        QaIntent intent,
        String objective,
        List<VerifiedContext> context,
        List<AnswerDigest> answers,
        Instant createdAt
    ) {
        QaIntentCatalog.Definition definition = catalog.definition(intent);
        List<VerifiedContext> orderedContext = context.stream()
            .sorted(Comparator.comparing(item -> item.kind().name()))
            .toList();
        Set<ContextKind> available = new HashSet<>(orderedContext.stream()
            .map(VerifiedContext::kind).toList());
        List<ClarificationQuestion> questions = definition.requiredContext().stream()
            .filter(kind -> !available.contains(kind))
            .map(kind -> new ClarificationQuestion(
                "missing:" + kind.name().toLowerCase(),
                kind,
                question(kind),
                true
            ))
            .toList();
        List<PlanStep> steps = definition.steps().stream()
            .map(this::step)
            .toList();
        AssistantPlan draft = new AssistantPlan(
            planId,
            scope.scopeHash(),
            intent,
            definition.title(),
            objective,
            QaAssistantHashing.objectiveHash(objective),
            questions.isEmpty() ? PlanStatus.READY : PlanStatus.NEEDS_CLARIFICATION,
            definition.risk(),
            orderedContext,
            questions,
            answers.stream().sorted(Comparator.comparing(AnswerDigest::questionId)).toList(),
            steps,
            createdAt,
            NO_HASH
        );
        return new AssistantPlan(
            draft.planId(), draft.scopeHash(), draft.intent(), draft.intentTitle(),
            draft.objective(), draft.objectiveHash(), draft.status(), draft.risk(),
            draft.context(), draft.questions(), draft.answers(), draft.steps(), draft.createdAt(),
            QaAssistantHashing.planHash(draft)
        );
    }

    private PlanStep step(QaIntentCatalog.StepTemplate template) {
        PlanStep draft = new PlanStep(
            template.code(), template.title(), template.description(), template.effect(),
            template.requiresApproval(), template.requiredContext(), NO_HASH
        );
        return new PlanStep(
            draft.stepCode(), draft.title(), draft.description(), draft.effect(),
            draft.requiresApproval(), draft.requiredContext(), QaAssistantHashing.stepHash(draft)
        );
    }

    private String question(ContextKind kind) {
        return switch (kind) {
            case REQUIREMENT_SNAPSHOT -> "Какую проверенную версию требований использовать?";
            case CHANGE_SET -> "Какой точный набор изменений нужно проверить?";
            case TEST_RUN_RECEIPT -> "Где находится официальная квитанция тестового прогона?";
            case EXPLORATION_CHARTER -> "Каковы цель, границы и условия остановки исследования?";
            case OPENAPI_SNAPSHOT -> "Какую проверенную версию OpenAPI использовать?";
            case CODE_SNAPSHOT -> "Какой проверенный коммит кода соответствует спецификации?";
            case ACCESS_POLICY -> "Какие подтверждённые роли и правила доступа действуют?";
            case DATA_SCHEMA -> "Какая проверенная схема и ограничения нужны для данных?";
            case PRIVACY_POLICY -> "Какая политика приватности и маскирования разрешена?";
            case RELEASE_CANDIDATE -> "Какой точный кандидат релиза оценивается?";
            case QUALITY_EVIDENCE -> "Где находится проверенный набор доказательств качества?";
            case ALLOWED_ENVIRONMENT -> "Какая изолированная среда явно разрешена для выполнения?";
        };
    }
}
