package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SecurityJourneyServiceTest {

    @Test
    void completesTheJourneyOnlyAfterExactApprovalAndOfficialReread() {
        FakeSandbox sandbox = new FakeSandbox();
        SecurityJourneyService service = service(sandbox);

        SecurityJourneySnapshot planned = service.prepare(
            SecurityJourneyTestFixtures.prepareCommand()
        ).block();
        ApproveDangerousActionsCommand approval = new ApproveDangerousActionsCommand(
            planned,
            UUID.fromString("41500000-0000-0000-0000-000000000003"),
            "security-reviewer", ApprovalDecision.APPROVED,
            SecurityJourneyTestFixtures.approvalEvidence(planned),
            "j5-approve-1", SecurityJourneyTestFixtures.NOW.plusSeconds(5)
        );
        SecurityJourneySnapshot approved = service.approveDangerousActions(approval).block();
        sandbox.snapshot.set(approved);

        SecurityJourneySnapshot executed = service.execute(new ExecuteCommand(
            approved,
            UUID.fromString("41500000-0000-0000-0000-000000000004"),
            UUID.fromString("41500000-0000-0000-0000-000000000005"),
            "j5-execute-1", SecurityJourneyTestFixtures.NOW.plusSeconds(6)
        )).block();

        assertEquals(JourneyStage.EXECUTED, executed.stage());
        assertEquals(AssessmentStatus.PASSED, executed.assessment().orElseThrow().status());
        assertEquals(1, sandbox.starts.get());
        assertEquals(1, sandbox.officialReads.get());
    }

    @Test
    void refusesToCallTheSandboxBeforeDangerousActionsAreApproved() {
        FakeSandbox sandbox = new FakeSandbox();
        SecurityJourneyService service = service(sandbox);
        SecurityJourneySnapshot planned = service.prepare(
            SecurityJourneyTestFixtures.prepareCommand()
        ).block();

        assertThrows(IllegalStateException.class, () -> service.execute(new ExecuteCommand(
            planned, UUID.randomUUID(), UUID.randomUUID(), "j5-execute-too-early",
            SecurityJourneyTestFixtures.NOW.plusSeconds(6)
        )).block());
        assertEquals(0, sandbox.starts.get());
    }

    private SecurityJourneyService service(FakeSandbox sandbox) {
        SecurityJourneyProperties properties = new SecurityJourneyProperties();
        return new SecurityJourneyService(
            request -> Mono.just(SecurityJourneyTestFixtures.sources()),
            (scope, sources) -> Mono.just(SecurityJourneyTestFixtures.ruleModel(false)),
            (scope, sources, plan) -> Mono.just(SecurityJourneyTestFixtures.generated(plan)),
            sandbox,
            new SecurityJourneyTestFixtures.InMemoryRepository(),
            new SecuritySourceVerifier(),
            new SecurityScenarioGenerator(properties),
            new SecuritySafetyPolicy(),
            new SecurityExecutionReceiptVerifier(),
            new SecurityAssessmentEvaluator(properties),
            new SecurityJourneyTransitionPolicy()
        );
    }

    private static final class FakeSandbox implements SecuritySandboxGateway {
        private final AtomicInteger starts = new AtomicInteger();
        private final AtomicInteger officialReads = new AtomicInteger();
        private final AtomicReference<SecurityJourneySnapshot> snapshot = new AtomicReference<>();
        private SecurityExecutionRequest request;

        @Override
        public Mono<SecurityExecutionHandle> start(SecurityExecutionRequest request) {
            starts.incrementAndGet();
            this.request = request;
            return Mono.just(SecurityJourneyTestFixtures.handle(request));
        }

        @Override
        public Mono<AuthoritativeSecurityExecution> fetchOfficial(SecurityExecutionHandle handle) {
            officialReads.incrementAndGet();
            return Mono.just(SecurityJourneyTestFixtures.authoritative(
                snapshot.get(), request, handle, "", false, List.of()
            ));
        }
    }
}
