package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;

final class RequirementJourneyTestFixtures {

    private RequirementJourneyTestFixtures() {
    }

    static Scope scope() {
        return new Scope(
                "tenant-a",
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                UUID.fromString("20000000-0000-0000-0000-000000000001"));
    }

    static PrepareCommand readyCommand(UUID workspaceId, UUID journeyId, UUID changeSetId) {
        UUID requirementId = UUID.randomUUID();
        UUID riskId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        Requirement requirement = new Requirement(
                requirementId,
                "Оплата заказа",
                "Пользователь оплачивает подтверждённый заказ банковской картой.",
                List.of(new AcceptanceCriterion(
                        "AC-PAY-1", "После успешной оплаты заказ получает статус PAID.", true)),
                List.of("Повторный запрос не должен создавать второе списание."),
                List.of(),
                List.of("REQ-42"));
        Risk risk = new Risk(
                riskId, RiskCategory.BUSINESS, RiskLevel.HIGH,
                "Повторное списание при повторе запроса.",
                List.of("AC-PAY-1"),
                "Использовать идемпотентный ключ операции.");
        TestPlan plan = new TestPlan(
                UUID.randomUUID(), requirementId,
                List.of(
                        new CoverageTarget(
                                CoverageTargetType.ACCEPTANCE_CRITERION,
                                "AC-PAY-1", CoverageDepth.DEEP, "Основной результат оплаты."),
                        new CoverageTarget(
                                CoverageTargetType.RISK,
                                riskId.toString(), CoverageDepth.DEEP, "Высокий риск двойного списания.")),
                List.of("Платёжный шлюз доступен в испытательной среде."),
                List.of(),
                "Позитивная оплата и повтор запроса с тем же ключом.");
        TestCase candidate = new TestCase(
                testCaseId, "PAYMENT-IDEMPOTENT-001", "Повтор успешной оплаты с тем же ключом",
                TestPriority.CRITICAL, TestKind.INTEGRATION,
                List.of("Есть подтверждённый заказ."),
                List.of(
                        new TestStep(1, "Отправить запрос оплаты с новым ключом.",
                                "Оплата подтверждена, заказ имеет статус PAID."),
                        new TestStep(2, "Повторить тот же запрос с тем же ключом.",
                                "Возвращена исходная операция, второго списания нет.")),
                List.of("AC-PAY-1"), List.of(riskId), List.of("payment", "idempotency"));
        DuplicateScan scan = new DuplicateScan(
                UUID.randomUUID(), "tms-duplicate-detector", "1",
                List.of(testCaseId), List.of(), "a".repeat(64), Instant.now());
        QualityReview review = passingReview(testCaseId);
        return new PrepareCommand(
                journeyId, changeSetId, workspaceId, "prepare-payment-1", scope(),
                requirement, List.of(risk), plan, List.of(candidate), scan,
                List.of(review), "qa-user");
    }

    static QualityReview passingReview(UUID testCaseId) {
        return new QualityReview(
                testCaseId, 90, 90, 90, 90, 90,
                QualityVerdict.PASSED, List.of(),
                "test-case-quality-gate", "1", "b".repeat(64));
    }

    static ServerApprovalClaim approvalClaim(
            PrepareCommand command,
            ChangeSet changeSet,
            String changeSetHash
    ) {
        Instant approvedAt = Instant.now();
        return new ServerApprovalClaim(
                UUID.randomUUID(), command.workspaceId(), command.journeyId(),
                changeSet.changeSetId(), changeSetHash, command.scope(),
                "qa-approval-server", "lead-qa", "c".repeat(64),
                approvedAt, approvedAt.plusSeconds(3_600));
    }

    static PublicationCommand publicationCommand(
            PrepareCommand prepare,
            ChangeSet changeSet,
            String changeSetHash
    ) {
        return new PublicationCommand(
                UUID.randomUUID(), prepare.workspaceId(), prepare.journeyId(), prepare.scope(),
                changeSet, changeSetHash, prepare.candidates(),
                RequirementPublicationKey.exact(
                        prepare.workspaceId(), prepare.journeyId(), changeSet.changeSetId(), changeSetHash),
                "orch-411-test", Duration.ofMinutes(5));
    }

    static Prepared prepared(PrepareCommand command) {
        RequirementJourneyPolicy policy = new RequirementJourneyPolicy();
        PreparationDecision decision = policy.evaluate(command);
        RequirementJourneyCodec codec = new RequirementJourneyCodec(
                new ObjectMapper().findAndRegisterModules());
        RequirementJourneyCodec.EncodedPreparation encoded = codec.encodePreparation(command, decision);
        return new Prepared(decision, encoded);
    }

    record Prepared(PreparationDecision decision, RequirementJourneyCodec.EncodedPreparation encoded) {
    }
}
