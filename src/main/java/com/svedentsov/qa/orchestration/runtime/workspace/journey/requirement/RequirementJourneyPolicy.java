package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;

/** Deterministic gates for clarification, coverage, duplicate handling, and test-case quality. */
@Component
public final class RequirementJourneyPolicy {

    public PreparationDecision evaluate(PrepareCommand command) {
        PrepareCommand value = java.util.Objects.requireNonNull(command, "command");
        validateCoordinates(value);

        List<String> clarifications = clarificationQuestions(value.requirement());
        if (!clarifications.isEmpty()) {
            return new PreparationDecision(
                    JourneyState.NEEDS_CLARIFICATION,
                    clarifications,
                    List.of("Требование нельзя безопасно превращать в тесты до получения ответов."),
                    null);
        }

        List<String> coverageBlockers = coverageBlockers(value);
        if (!coverageBlockers.isEmpty()) {
            return new PreparationDecision(
                    JourneyState.QUALITY_BLOCKED, List.of(), coverageBlockers, null);
        }

        List<String> duplicateBlockers = duplicateBlockers(value);
        if (!duplicateBlockers.isEmpty()) {
            return new PreparationDecision(
                    JourneyState.DUPLICATE_REVIEW_REQUIRED, List.of(), duplicateBlockers, null);
        }

        List<ChangeOperation> operations = operations(value);
        Set<UUID> publishable = operations.stream()
                .filter(operation -> operation.action() != ChangeAction.SKIP_DUPLICATE)
                .map(ChangeOperation::candidateCaseId)
                .collect(java.util.stream.Collectors.toSet());
        if (publishable.isEmpty()) {
            return new PreparationDecision(
                    JourneyState.QUALITY_BLOCKED,
                    List.of(),
                    List.of("Все кандидаты признаны дублями; публикуемых изменений нет."),
                    null);
        }

        List<String> qualityBlockers = qualityBlockers(value, publishable);
        if (!qualityBlockers.isEmpty()) {
            return new PreparationDecision(
                    JourneyState.QUALITY_BLOCKED, List.of(), qualityBlockers, null);
        }

        long creates = operations.stream().filter(item -> item.action() == ChangeAction.CREATE).count();
        long updates = operations.stream().filter(item -> item.action() == ChangeAction.UPDATE).count();
        long skipped = operations.stream().filter(item -> item.action() == ChangeAction.SKIP_DUPLICATE).count();
        ChangeSet changeSet = new ChangeSet(
                value.changeSetId(),
                value.requirement().requirementId(),
                value.plan().planId(),
                operations,
                "Подготовлено: создать %d, обновить %d, пропустить как дубли %d."
                        .formatted(creates, updates, skipped));
        return new PreparationDecision(
                JourneyState.READY_FOR_APPROVAL, List.of(), List.of(), changeSet);
    }

    private void validateCoordinates(PrepareCommand command) {
        if (!command.plan().requirementId().equals(command.requirement().requirementId())) {
            throw invalid("План относится к другому требованию.");
        }
        Set<String> criterionIds = command.requirement().acceptanceCriteria().stream()
                .map(AcceptanceCriterion::criterionId)
                .collect(java.util.stream.Collectors.toSet());
        Set<UUID> riskIds = command.risks().stream().map(Risk::riskId)
                .collect(java.util.stream.Collectors.toSet());
        for (Risk risk : command.risks()) {
            if (!criterionIds.containsAll(risk.affectedCriterionIds())) {
                throw invalid("Риск ссылается на неизвестный критерий приёмки: " + risk.riskId());
            }
        }
        for (CoverageTarget target : command.plan().coverageTargets()) {
            if (target.type() == CoverageTargetType.ACCEPTANCE_CRITERION
                    && !criterionIds.contains(target.referenceId())) {
                throw invalid("План ссылается на неизвестный критерий: " + target.referenceId());
            }
            if (target.type() == CoverageTargetType.RISK) {
                UUID riskId;
                try {
                    riskId = UUID.fromString(target.referenceId());
                } catch (IllegalArgumentException error) {
                    throw invalid("Ссылка плана на риск должна быть UUID.", error);
                }
                if (!riskIds.contains(riskId)) {
                    throw invalid("План ссылается на неизвестный риск: " + target.referenceId());
                }
            }
        }
        Set<UUID> candidateIds = command.candidates().stream().map(TestCase::testCaseId)
                .collect(java.util.stream.Collectors.toSet());
        for (TestCase candidate : command.candidates()) {
            if (!criterionIds.containsAll(candidate.criterionIds())) {
                throw invalid("Тест-кейс ссылается на неизвестный критерий: " + candidate.stableKey());
            }
            if (!riskIds.containsAll(candidate.riskIds())) {
                throw invalid("Тест-кейс ссылается на неизвестный риск: " + candidate.stableKey());
            }
        }
        if (!candidateIds.containsAll(command.duplicateScan().scannedCandidateIds())
                || !candidateIds.containsAll(command.duplicateScan().findings().stream()
                .map(DuplicateFinding::candidateCaseId).toList())) {
            throw invalid("Проверка дублей содержит чужой тест-кейс.");
        }
        if (!new HashSet<>(command.duplicateScan().scannedCandidateIds()).containsAll(
                command.duplicateScan().findings().stream()
                        .map(DuplicateFinding::candidateCaseId).toList())) {
            throw invalid("Найденный дубль относится к кандидату, который не был проверен.");
        }
        if (!candidateIds.containsAll(command.qualityReviews().stream()
                .map(QualityReview::candidateCaseId).toList())) {
            throw invalid("Проверка качества содержит чужой тест-кейс.");
        }
    }

    private List<String> clarificationQuestions(Requirement requirement) {
        List<String> result = new ArrayList<>();
        if (requirement.acceptanceCriteria().isEmpty()) {
            result.add("Какие наблюдаемые критерии приёмки подтверждают выполнение требования?");
        }
        result.addAll(requirement.openQuestions());
        requirement.acceptanceCriteria().stream()
                .filter(criterion -> !criterion.verifiable())
                .map(criterion -> "Как однозначно проверить критерий %s: %s"
                        .formatted(criterion.criterionId(), criterion.statement()))
                .forEach(result::add);
        return List.copyOf(result);
    }

    private List<String> coverageBlockers(PrepareCommand command) {
        List<String> result = new ArrayList<>();
        if (command.candidates().isEmpty()) {
            result.add("Не создан ни один кандидат тест-кейса.");
            return result;
        }
        Set<String> plannedCriteria = references(
                command.plan(), CoverageTargetType.ACCEPTANCE_CRITERION);
        Set<String> testedCriteria = command.candidates().stream()
                .flatMap(candidate -> candidate.criterionIds().stream())
                .collect(java.util.stream.Collectors.toSet());
        for (AcceptanceCriterion criterion : command.requirement().acceptanceCriteria()) {
            if (!plannedCriteria.contains(criterion.criterionId())) {
                result.add("План не покрывает критерий " + criterion.criterionId() + ".");
            }
            if (!testedCriteria.contains(criterion.criterionId())) {
                result.add("Нет тест-кейса для критерия " + criterion.criterionId() + ".");
            }
        }

        Set<String> plannedRisks = references(command.plan(), CoverageTargetType.RISK);
        Set<UUID> testedRisks = command.candidates().stream()
                .flatMap(candidate -> candidate.riskIds().stream())
                .collect(java.util.stream.Collectors.toSet());
        command.risks().stream()
                .filter(risk -> risk.level() == RiskLevel.HIGH || risk.level() == RiskLevel.CRITICAL)
                .forEach(risk -> {
                    if (!plannedRisks.contains(risk.riskId().toString())) {
                        result.add("План не покрывает высокий риск " + risk.riskId() + ".");
                    }
                    if (!testedRisks.contains(risk.riskId())) {
                        result.add("Нет тест-кейса для высокого риска " + risk.riskId() + ".");
                    }
                });
        return List.copyOf(result);
    }

    private Set<String> references(TestPlan plan, CoverageTargetType type) {
        return plan.coverageTargets().stream()
                .filter(target -> target.type() == type)
                .map(CoverageTarget::referenceId)
                .collect(java.util.stream.Collectors.toSet());
    }

    private List<String> duplicateBlockers(PrepareCommand command) {
        List<String> result = new ArrayList<>();
        Set<UUID> candidates = command.candidates().stream().map(TestCase::testCaseId)
                .collect(java.util.stream.Collectors.toSet());
        Set<UUID> scanned = new HashSet<>(command.duplicateScan().scannedCandidateIds());
        if (!scanned.equals(candidates)) {
            Set<UUID> missing = new HashSet<>(candidates);
            missing.removeAll(scanned);
            result.add("Не завершена проверка дублей для кандидатов: " + missing + ".");
        }
        for (DuplicateFinding finding : command.duplicateScan().findings()) {
            if (finding.decision() == DuplicateDecision.NEEDS_REVIEW) {
                result.add("Нужно решение по возможному дублю кандидата "
                        + finding.candidateCaseId() + ".");
            }
            if (finding.decision() == DuplicateDecision.KEEP_SEPARATE
                    && (finding.kind() == DuplicateKind.EXACT
                    || finding.similarityBasisPoints() >= 9_000)) {
                result.add("Сильный дубль нельзя оставить отдельным без дополнительного решения: "
                        + finding.candidateCaseId() + ".");
            }
        }
        return List.copyOf(result);
    }

    private List<ChangeOperation> operations(PrepareCommand command) {
        Map<UUID, DuplicateFinding> findings = new HashMap<>();
        command.duplicateScan().findings().forEach(item -> findings.put(item.candidateCaseId(), item));
        return command.candidates().stream().map(candidate -> {
            DuplicateFinding finding = findings.get(candidate.testCaseId());
            if (finding == null || finding.decision() == DuplicateDecision.KEEP_SEPARATE) {
                return new ChangeOperation(
                        candidate.testCaseId(), ChangeAction.CREATE, "",
                        finding == null ? "Новый тест-кейс; дубли не обнаружены."
                                : "Похожий тест проверяет другой сценарий и сохраняется отдельно.");
            }
            if (finding.decision() == DuplicateDecision.MERGE_WITH_EXISTING) {
                return new ChangeOperation(
                        candidate.testCaseId(), ChangeAction.UPDATE, finding.existingTmsCaseId(),
                        "Изменения объединяются с существующим тест-кейсом.");
            }
            if (finding.decision() == DuplicateDecision.SKIP_AS_DUPLICATE) {
                return new ChangeOperation(
                        candidate.testCaseId(), ChangeAction.SKIP_DUPLICATE, finding.existingTmsCaseId(),
                        "Кандидат совпадает с существующим тест-кейсом и не публикуется.");
            }
            throw invalid("Неразрешённый дубль дошёл до формирования набора изменений.");
        }).toList();
    }

    private List<String> qualityBlockers(PrepareCommand command, Set<UUID> publishable) {
        Map<UUID, QualityReview> reviews = new HashMap<>();
        command.qualityReviews().forEach(review -> reviews.put(review.candidateCaseId(), review));
        List<String> result = new ArrayList<>();
        for (UUID candidateId : publishable) {
            QualityReview review = reviews.get(candidateId);
            if (review == null) {
                result.add("Нет проверки качества для кандидата " + candidateId + ".");
            } else if (!review.passesGate()) {
                result.add("Кандидат %s не прошёл проверку качества: итог %s, средняя оценка %d."
                        .formatted(candidateId, review.verdict(), review.averageScore()));
            }
        }
        return List.copyOf(result);
    }

    private RequirementJourneyException invalid(String message) {
        return invalid(message, null);
    }

    private RequirementJourneyException invalid(String message, Throwable cause) {
        return new RequirementJourneyException(
                RequirementJourneyFailureCode.INVALID_COMMAND, message, cause);
    }
}
