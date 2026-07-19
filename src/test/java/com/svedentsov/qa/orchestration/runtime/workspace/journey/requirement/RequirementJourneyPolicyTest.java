package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;

class RequirementJourneyPolicyTest {

    private final RequirementJourneyPolicy policy = new RequirementJourneyPolicy();

    @Test
    void ambiguousRequirementProducesExplicitNeedsClarification() {
        PrepareCommand base = command();
        Requirement ambiguous = new Requirement(
                base.requirement().requirementId(), base.requirement().title(),
                base.requirement().statement(),
                List.of(new AcceptanceCriterion(
                        "AC-PAY-1", "Оплата должна работать быстро.", false)),
                base.requirement().businessRules(),
                List.of("Какое предельное время ответа считается допустимым?"),
                base.requirement().sourceReferences());

        PreparationDecision decision = policy.evaluate(copy(base, ambiguous, base.duplicateScan(),
                base.qualityReviews()));

        assertThat(decision.state()).isEqualTo(JourneyState.NEEDS_CLARIFICATION);
        assertThat(decision.clarificationQuestions())
                .contains("Какое предельное время ответа считается допустимым?")
                .anyMatch(question -> question.contains("AC-PAY-1"));
        assertThat(decision.changeSet()).isNull();
    }

    @Test
    void unresolvedStrongDuplicateBlocksChangeSet() {
        PrepareCommand base = command();
        UUID candidateId = base.candidates().getFirst().testCaseId();
        DuplicateFinding finding = new DuplicateFinding(
                candidateId, "TMS-100", DuplicateKind.EXACT, 9_900,
                DuplicateDecision.NEEDS_REVIEW,
                "Шаги и ожидаемые результаты совпадают.", "d".repeat(64));
        DuplicateScan scan = new DuplicateScan(
                UUID.randomUUID(), "duplicate-detector", "1",
                List.of(candidateId), List.of(finding), "e".repeat(64), Instant.now());

        PreparationDecision decision = policy.evaluate(copy(
                base, base.requirement(), scan, base.qualityReviews()));

        assertThat(decision.state()).isEqualTo(JourneyState.DUPLICATE_REVIEW_REQUIRED);
        assertThat(decision.blockers()).anyMatch(item -> item.contains("решение"));
        assertThat(decision.changeSet()).isNull();
    }

    @Test
    void failedQualityReviewBlocksPublication() {
        PrepareCommand base = command();
        UUID candidateId = base.candidates().getFirst().testCaseId();
        QualityReview failed = new QualityReview(
                candidateId, 90, 60, 90, 90, 90,
                QualityVerdict.REWORK, List.of("Сценарий не атомарен."),
                "quality-gate", "1", "f".repeat(64));

        PreparationDecision decision = policy.evaluate(copy(
                base, base.requirement(), base.duplicateScan(), List.of(failed)));

        assertThat(decision.state()).isEqualTo(JourneyState.QUALITY_BLOCKED);
        assertThat(decision.blockers()).anyMatch(item -> item.contains("качества"));
        assertThat(decision.changeSet()).isNull();
    }

    @Test
    void resolvedDuplicateAndPassedQualityProduceTypedUpdateChangeSet() {
        PrepareCommand base = command();
        UUID candidateId = base.candidates().getFirst().testCaseId();
        DuplicateFinding finding = new DuplicateFinding(
                candidateId, "TMS-100", DuplicateKind.SEMANTIC, 9_100,
                DuplicateDecision.MERGE_WITH_EXISTING,
                "Кандидат расширяет существующий тест проверкой повторного запроса.",
                "1".repeat(64));
        DuplicateScan scan = new DuplicateScan(
                UUID.randomUUID(), "duplicate-detector", "1",
                List.of(candidateId), List.of(finding), "2".repeat(64), Instant.now());

        PreparationDecision decision = policy.evaluate(copy(
                base, base.requirement(), scan, base.qualityReviews()));

        assertThat(decision.state()).isEqualTo(JourneyState.READY_FOR_APPROVAL);
        assertThat(decision.changeSet()).isNotNull();
        assertThat(decision.changeSet().operations()).singleElement().satisfies(operation -> {
            assertThat(operation.action()).isEqualTo(ChangeAction.UPDATE);
            assertThat(operation.targetTmsCaseId()).isEqualTo("TMS-100");
        });
    }

    @Test
    void exactPublicationKeyIsStableAndBoundToTheChangeSetHash() {
        UUID workspace = UUID.randomUUID();
        UUID journey = UUID.randomUUID();
        UUID changeSet = UUID.randomUUID();

        String first = RequirementPublicationKey.exact(
                workspace, journey, changeSet, "a".repeat(64));
        String same = RequirementPublicationKey.exact(
                workspace, journey, changeSet, "a".repeat(64));
        String changed = RequirementPublicationKey.exact(
                workspace, journey, changeSet, "b".repeat(64));

        assertThat(first).isEqualTo(same).isNotEqualTo(changed).hasSizeLessThanOrEqualTo(160);
    }

    private PrepareCommand command() {
        return RequirementJourneyTestFixtures.readyCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    }

    private PrepareCommand copy(
            PrepareCommand source,
            Requirement requirement,
            DuplicateScan duplicateScan,
            List<QualityReview> reviews
    ) {
        return new PrepareCommand(
                source.journeyId(), source.changeSetId(), source.workspaceId(), source.requestKey(),
                source.scope(), requirement, source.risks(), source.plan(), source.candidates(),
                duplicateScan, reviews, source.createdBy());
    }
}
