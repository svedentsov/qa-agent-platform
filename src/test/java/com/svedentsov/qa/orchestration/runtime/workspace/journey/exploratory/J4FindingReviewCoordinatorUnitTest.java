package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanVerdict;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.RunCommand;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryTestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J4FindingReviewCoordinatorUnitTest {

    private static final UUID PAUSE_ID = uuid("j4-pause");
    private static final UUID REVIEW_ID = uuid("j4-review");
    private static final UUID WORKSPACE_RUN_ID = uuid("j4-workspace-run");
    private static final UUID ASSISTANT_RUN_ID = uuid("j4-assistant-run");
    private static final UUID REVIEW_STEP_ID = uuid("j4-review-step");
    private static final UUID REVIEW_TASK_ID = uuid("j4-review-task");
    private static final UUID PROJECT_ID = uuid("j4-project");
    private static final UUID SESSION_ID = uuid("j4-session");
    private static final Instant REQUESTED_AT = NOW.plusSeconds(60);

    @Test
    void completesFindingReviewAndBuildsOnlyAuthoritativeClaims() throws Exception {
        JourneyData journey = journey();
        Fixture fixture = new Fixture(journey);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        when(security.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            new RequestIdentity("reviewer", "reviewer-42", List.of(), List.of())));
        J4FindingReviewCoordinator coordinator = new J4FindingReviewCoordinator(
            fixture.database(), MAPPER, security);

        var registration = coordinator.register(new J4FindingReviewCoordinator.RegisterCommand(
            PAUSE_ID, REVIEW_ID, journey.findings.packageId(), WORKSPACE_RUN_ID,
            REVIEW_STEP_ID, "register-review")).block();
        assertThat(registration).isNotNull();
        assertThat(registration.createdNew()).isTrue();
        assertThat(registration.packageHash()).isEqualTo(journey.findings.packageHash());
        assertThat(coordinator.waitForReview(new J4FindingReviewCoordinator.WaitCommand(
            PAUSE_ID, REVIEW_TASK_ID, "review-worker", 3)).block().reviewComplete()).isFalse();
        assertThat(coordinator.belongsToScope(PAUSE_ID, scope().workspaceId(),
            "tenant-j4", PROJECT_ID, SESSION_ID).block()).isTrue();

        var pending = coordinator.find(PAUSE_ID).block();
        assertThat(pending).isNotNull();
        assertThat(pending.reviewState())
            .isEqualTo(J4FindingReviewCoordinator.ReviewState.PENDING);
        assertThat(coordinator.findByAssistantRun(ASSISTANT_RUN_ID, scope().workspaceId(),
            "tenant-j4", PROJECT_ID, SESSION_ID).block()).isEqualTo(pending);

        UUID materialId = journey.findings.findings().getFirst().evidenceArtifactIds().getFirst();
        assertThat(coordinator.materialClaim(PAUSE_ID, materialId).block().artifactId())
            .isEqualTo(materialId);
        assertThatThrownBy(() -> coordinator.materialClaim(PAUSE_ID, uuid("foreign-material")).block())
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("J4_FINDING_MATERIAL_NOT_REFERENCED");

        var finding = journey.findings.findings().getFirst();
        var completed = coordinator.decide(new J4FindingReviewCoordinator.DecisionCommand(
            uuid("j4-decision"), PAUSE_ID, finding.findingId(), HumanVerdict.CONFIRMED,
            true, "reproduced independently", "confirm-finding")).block();
        assertThat(completed.reviewState())
            .isEqualTo(J4FindingReviewCoordinator.ReviewState.COMPLETED);
        assertThat(completed.findings().getFirst().decision()).isPresent();

        var claim = coordinator.authoritativeClaim(journey.findings).block();
        assertThat(claim).isNotNull();
        assertThat(claim.reviewerSubject()).isEqualTo("reviewer-42");
        assertThat(claim.items()).singleElement().satisfies(item -> {
            assertThat(item.verdict()).isEqualTo(HumanVerdict.CONFIRMED);
            assertThat(item.reproducedByHuman()).isTrue();
        });
        assertThat(coordinator.waitForReview(new J4FindingReviewCoordinator.WaitCommand(
            PAUSE_ID, REVIEW_TASK_ID, "review-worker", 4)).block().reviewComplete()).isTrue();

        JourneyData substituted = journey();
        assertThatThrownBy(() -> coordinator.authoritativeClaim(substituted.findings).block())
            .isInstanceOf(SecurityException.class)
            .hasMessage("J4_FINDING_REVIEW_PACKAGE_SUBSTITUTION");
        fixture.decisions.add(fixture.decisions.getFirst());
        assertThatThrownBy(() -> coordinator.authoritativeClaim(journey.findings).block())
            .isInstanceOf(SecurityException.class)
            .hasMessage("J4_FINDING_REVIEW_DECISION_DUPLICATED");
    }

    @Test
    void deniesAnUntrustedReviewer() throws Exception {
        Fixture fixture = new Fixture(journey());
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        when(security.getCurrentTrustedIdentity()).thenReturn(Mono.empty());
        J4FindingReviewCoordinator coordinator = new J4FindingReviewCoordinator(
            fixture.database(), MAPPER, security);

        assertThatThrownBy(() -> coordinator.decide(new J4FindingReviewCoordinator.DecisionCommand(
            uuid("untrusted-decision"), PAUSE_ID,
            fixture.journey.findings.findings().getFirst().findingId(),
            HumanVerdict.REJECTED, false, "not accepted", "reject-untrusted")).block())
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("J4_FINDING_REVIEW_TRUSTED_ACTOR_REQUIRED");
    }

    private static final class Fixture {
        private final JourneyData journey;
        private final List<Map<String, Object>> decisions = new ArrayList<>();

        private Fixture(JourneyData journey) {
            this.journey = journey;
        }

        private DatabaseClient database() {
            DatabaseClient database = mock(DatabaseClient.class);
            when(database.sql(anyString())).thenAnswer(invocation ->
                executeSpec(invocation.getArgument(0)));
            return database;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private DatabaseClient.GenericExecuteSpec executeSpec(String sql) {
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
            Map<String, Object> bindings = new LinkedHashMap<>();
            when(spec.bind(anyString(), any())).thenAnswer(invocation -> {
                bindings.put(invocation.getArgument(0), invocation.getArgument(1));
                return spec;
            });
            when(spec.map(any(BiFunction.class))).thenAnswer(invocation -> {
                BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
                RowsFetchSpec rows = mock(RowsFetchSpec.class);
                when(rows.one()).thenReturn(Mono.defer(() -> {
                    transition(sql, bindings);
                    return Mono.just(mapper.apply(row(baseValues()), mock(RowMetadata.class)));
                }));
                when(rows.all()).thenReturn(Flux.defer(() -> Flux.fromIterable(decisions)
                    .map(values -> mapper.apply(row(values), mock(RowMetadata.class)))));
                return rows;
            });
            return spec;
        }

        private void transition(String sql, Map<String, Object> bindings) {
            if (!sql.contains("decide_agent_exploratory_finding_review")) return;
            Map<String, Object> decision = new LinkedHashMap<>();
            decision.put("decision_id", bindings.get("decisionId"));
            decision.put("finding_id", bindings.get("findingId"));
            decision.put("verdict", bindings.get("verdict"));
            decision.put("reproduced_by_human", bindings.get("reproducedByHuman"));
            decision.put("reviewer_subject", bindings.get("reviewerSubject"));
            decision.put("note_hash", bindings.get("noteHash"));
            decision.put("idempotency_key", bindings.get("idempotencyKey"));
            decision.put("decided_at", NOW.plusSeconds(90));
            decision.put("decision_hash", sha("decision:" + bindings.get("decisionId")));
            decisions.removeIf(existing -> existing.get("finding_id").equals(bindings.get("findingId")));
            decisions.add(decision);
        }

        private Map<String, Object> baseValues() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("pause_id", PAUSE_ID);
            values.put("review_id", REVIEW_ID);
            values.put("package_id", journey.findings.packageId());
            values.put("workspace_id", journey.findings.scope().workspaceId());
            values.put("workspace_run_id", WORKSPACE_RUN_ID);
            values.put("assistant_run_id", ASSISTANT_RUN_ID);
            values.put("review_step_id", REVIEW_STEP_ID);
            values.put("review_task_id", REVIEW_TASK_ID);
            values.put("package_hash", journey.findings.packageHash());
            values.put("run_hash", journey.run.runHash());
            values.put("requested_by", "run-owner");
            values.put("requested_at", REQUESTED_AT);
            values.put("pause_hash", sha("pause-hash"));
            values.put("findings_json", json(journey.findings));
            values.put("run_json", json(journey.run));
            values.put("task_status", decisions.isEmpty() ? "WAITING_APPROVAL" : "QUEUED");
            values.put("database_now", NOW.plusSeconds(100));
            values.put("receipt_hash", sha("review-receipt"));
            values.put("created_new", true);
            values.put("review_complete", !decisions.isEmpty());
            values.put("exact_scope", true);
            values.put("decision_id", uuid("stored-decision"));
            return values;
        }
    }

    private static JourneyData journey() {
        ExploratoryTestFixtures.InMemoryRepository repository =
            new ExploratoryTestFixtures.InMemoryRepository();
        ExploratoryJourneyService service = new ExploratoryJourneyService(
            new ExploratoryTestFixtures.FakeBrowser(),
            new ExploratoryTestFixtures.FakeBrowserVerifier(), repository, HASHING);
        ExplorationPlan plan = service.prepare(
            prepareCommand(ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ExplorationRun run = service.run(new RunCommand(
            UUID.randomUUID(), plan, List.of(action(1)), NOW)).block();
        FindingPackage findings = service.recordFindings(new FindingCommand(
            UUID.randomUUID(), run, List.of(finding(run)), NOW.plusSeconds(50))).block();
        return new JourneyData(run, findings);
    }

    private static Row row(Map<String, Object> values) {
        Row row = mock(Row.class);
        when(row.get(anyString(), any(Class.class))).thenAnswer(invocation ->
            values.get(invocation.getArgument(0)));
        when(row.get(anyString(), any(Class.class))).thenAnswer(invocation ->
            values.get(invocation.getArgument(0)));
        return row;
    }

    private static String json(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static UUID uuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private record JourneyData(ExplorationRun run, FindingPackage findings) { }
}
