package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ReleaseEvidenceSelectionRegistryBoundaryTest {

    private static final String HASH = "a".repeat(64);
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID WORKSPACE = UUID.randomUUID();
    private static final UUID BOARD = UUID.randomUUID();
    private static final UUID TASK = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final ReleaseEvidenceSelectionRegistry registry = new ReleaseEvidenceSelectionRegistry(
            mock(DatabaseClient.class), mapper);
    private final ReleaseScope scope = new ReleaseScope(
            "tenant", PROJECT, WORKSPACE, BOARD, TASK,
            "release", "1.0", "candidate", "stage", "b".repeat(40));

    @Test
    void exactTextEnumAndArtifactReferenceValidationRejectsEveryUnsafeShape() {
        ObjectNode exact = mapper.createObjectNode()
                .put("schemaVersion", "v1")
                .put("value", "ok");
        assertThat(bool("exactValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                null, "v1", Set.of("schemaVersion", "value"))).isFalse();
        assertThat(bool("exactValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                mapper.valueToTree("text"), "v1", Set.of())).isFalse();
        assertThat(bool("exactValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                exact, "v1", Set.of("schemaVersion"))).isFalse();
        assertThat(bool("exactValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                exact, "v2", Set.of("schemaVersion", "value"))).isFalse();
        assertThat(bool("exactValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                exact, "v1", Set.of("schemaVersion", "value"))).isTrue();

        assertThat(text(null, "value")).isNull();
        assertThat(text(mapper.valueToTree("text"), "value")).isNull();
        assertThat(text(object("value", 42), "value")).isNull();
        assertThat(text(object("value", ""), "value")).isEmpty();
        assertThat(text(object("value", "ok"), "value")).isEqualTo("ok");
        assertThat(nonBlank(object("value", ""))).isFalse();
        assertThat(nonBlank(object("value", " \t"))).isFalse();
        assertThat(nonBlank(object("value", "bad\0value"))).isFalse();
        assertThat(nonBlank(object("value", "ok"))).isTrue();

        for (String unsafe : List.of(
                "", "wrong://sanitized/a", "artifact://sanitized/", "artifact://sanitized/../x",
                "artifact://sanitized/a//b", "artifact://sanitized/a@b",
                "artifact://sanitized/a\\b", "artifact://sanitized/-bad"
        )) {
            assertThat(safeArtifactRef(unsafe)).as(unsafe).isFalse();
        }
        assertThat(safeArtifactRef(null)).isFalse();
        assertThat(safeArtifactRef("artifact://sanitized/a/b-c_1.json")).isTrue();

        assertThat(bool("enumValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                null, "value", Set.of("OK"))).isFalse();
        assertThat(bool("enumValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                object("value", "BAD"), "value", Set.of("OK"))).isFalse();
        assertThat(bool("enumValue", new Class<?>[]{JsonNode.class, String.class, Set.class},
                object("value", "OK"), "value", Set.of("OK"))).isTrue();
    }

    @Test
    void uuidHashAndInstantValidatorsCoverNullWrongZeroValidAndMalformedValues() {
        UUID id = UUID.randomUUID();
        String zeroUuid = new UUID(0L, 0L).toString();
        for (JsonNode value : List.of(
                JsonNodeFactory.instance.numberNode(1),
                JsonNodeFactory.instance.textNode("bad"),
                JsonNodeFactory.instance.textNode(zeroUuid)
        )) {
            assertThat(bool("isUuid", new Class<?>[]{JsonNode.class}, value)).isFalse();
        }
        assertThat(bool("isUuid", new Class<?>[]{JsonNode.class}, (Object) null)).isFalse();
        assertThat(bool("isUuid", new Class<?>[]{JsonNode.class}, mapper.valueToTree(id.toString()))).isTrue();
        assertThat(bool("uuidValue", new Class<?>[]{JsonNode.class, String.class}, null, "id")).isFalse();
        assertThat(bool("uuidValue", new Class<?>[]{JsonNode.class, String.class}, object("id", id.toString()), "id"))
                .isTrue();

        assertThat((UUID) invoke("uuid", new Class<?>[]{JsonNode.class, String.class}, null, "id")).isNull();
        assertThat((UUID) invoke("uuid", new Class<?>[]{JsonNode.class, String.class}, object("id", 1), "id")).isNull();
        assertThat((UUID) invoke("uuid", new Class<?>[]{JsonNode.class, String.class}, object("id", "bad"), "id")).isNull();
        assertThat((UUID) invoke("uuid", new Class<?>[]{JsonNode.class, String.class}, object("id", zeroUuid), "id")).isNull();
        assertThat((UUID) invoke("uuid", new Class<?>[]{JsonNode.class, String.class}, object("id", id.toString()), "id"))
                .isEqualTo(id);
        assertThat(bool("sameUuid", new Class<?>[]{UUID.class, JsonNode.class, String.class},
                null, object("other", "value"), "id")).isTrue();
        assertThat(bool("sameUuid", new Class<?>[]{UUID.class, JsonNode.class, String.class},
                id, object("id", UUID.randomUUID().toString()), "id")).isFalse();
        assertThat(bool("sameUuid", new Class<?>[]{UUID.class, JsonNode.class, String.class},
                id, object("id", id.toString()), "id")).isTrue();

        assertThat(bool("shaValue", new Class<?>[]{JsonNode.class, String.class}, null, "hash")).isFalse();
        assertThat(bool("shaValue", new Class<?>[]{JsonNode.class, String.class}, object("hash", "A".repeat(64)), "hash"))
                .isFalse();
        assertThat(bool("shaValue", new Class<?>[]{JsonNode.class, String.class}, object("hash", HASH), "hash"))
                .isTrue();
        assertThat(bool("proofShaValue", new Class<?>[]{JsonNode.class, String.class}, object("hash", "0".repeat(64)), "hash"))
                .isFalse();
        assertThat(bool("proofShaValue", new Class<?>[]{JsonNode.class, String.class}, object("hash", EMPTY_SHA256), "hash"))
                .isFalse();
        assertThat(bool("proofShaValue", new Class<?>[]{JsonNode.class, String.class}, object("hash", HASH), "hash"))
                .isTrue();

        assertThat(bool("instantValue", new Class<?>[]{JsonNode.class, String.class}, null, "at")).isFalse();
        assertThat(bool("instantValue", new Class<?>[]{JsonNode.class, String.class}, object("at", "bad"), "at"))
                .isFalse();
        assertThat(bool("instantValue", new Class<?>[]{JsonNode.class, String.class}, object("at", "2026-01-01T00:00:00Z"), "at"))
                .isTrue();
        assertThat((Instant) invoke("instant", new Class<?>[]{JsonNode.class, String.class}, null, "at")).isNull();
        assertThat((Instant) invoke("instant", new Class<?>[]{JsonNode.class, String.class}, object("at", "bad"), "at"))
                .isNull();
        Instant instant = Instant.parse("2026-01-01T00:00:00Z");
        assertThat((Instant) invoke("instant", new Class<?>[]{JsonNode.class, String.class},
                object("at", instant.toString()), "at")).isEqualTo(instant);

        assertThat(sameDatabaseInstant(null, instant)).isFalse();
        assertThat(sameDatabaseInstant(instant, null)).isFalse();
        assertThat(sameDatabaseInstant(instant, instant.plusNanos(999))).isTrue();
        assertThat(sameDatabaseInstant(instant, instant.plusNanos(1_000))).isFalse();
    }

    @Test
    void numericMetricRevisionAndSetHelpersCoverTypeRangesAndDuplicates() {
        assertThat(integerValue(null, "value")).isNull();
        assertThat(integerValue(mapper.valueToTree(1), "value")).isNull();
        assertThat(integerValue(object("value", "1"), "value")).isNull();
        assertThat(integerValue(object("value", Long.MAX_VALUE), "value")).isNull();
        assertThat(integerValue(object("value", 12), "value")).isEqualTo(12);
        assertThat(longValue(null, "value")).isNull();
        assertThat(longValue(mapper.valueToTree(1), "value")).isNull();
        assertThat(longValue(object("value", "1"), "value")).isNull();
        assertThat(longValue(object("value", mapper.getNodeFactory().numberNode(new java.math.BigInteger("9".repeat(40)))), "value"))
                .isNull();
        assertThat(longValue(object("value", 12L), "value")).isEqualTo(12L);

        assertThat(measured(null)).isNull();
        assertThat(measured(mapper.valueToTree("metric"))).isNull();
        assertThat(measured(object("evaluated", true))).isNull();
        assertThat(measured(object(Map.of("evaluated", "true", "basisPoints", 1)))).isNull();
        assertThat(measured(object(Map.of("evaluated", false, "basisPoints", 1)))).isNull();
        assertThat(measured(object(Map.of("evaluated", true, "basisPoints", "1")))).isNull();
        assertThat(measured(object(Map.of("evaluated", true, "basisPoints", 1)))).isEqualTo(1);
        assertThat(basisPoints(-1)).isFalse();
        assertThat(basisPoints(0)).isTrue();
        assertThat(basisPoints(10_000)).isTrue();
        assertThat(basisPoints(10_001)).isFalse();

        assertThat(sameText(null, mapper.valueToTree("a"))).isFalse();
        assertThat(sameText(mapper.valueToTree(1), mapper.valueToTree("1"))).isFalse();
        assertThat(sameText(mapper.valueToTree("a"), mapper.valueToTree("b"))).isFalse();
        assertThat(sameText(mapper.valueToTree("a"), mapper.valueToTree("a"))).isTrue();
        assertThat(exactRevision(null, "abc")).isFalse();
        assertThat(exactRevision(mapper.valueToTree(1), "abc")).isFalse();
        assertThat(exactRevision(mapper.valueToTree(" ABC "), "abc")).isTrue();
        assertThat(exactRevision(mapper.valueToTree("def"), "abc")).isFalse();
        assertThat(revisionValue(null, "revision")).isFalse();
        assertThat(revisionValue(object("revision", "a".repeat(39)), "revision")).isFalse();
        assertThat(revisionValue(object("revision", "A".repeat(40)), "revision")).isTrue();
        assertThat(revisionValue(object("revision", "a".repeat(64)), "revision")).isTrue();

        assertThat(textSet(null)).isNull();
        assertThat(textSet(mapper.valueToTree("text"))).isNull();
        assertThat(textSet(mapper.valueToTree(List.of()))).isEmpty();
        assertThat(textSet(mapper.valueToTree(List.of(1)))).isNull();
        assertThat(textSet(mapper.valueToTree(List.of("")))).isNull();
        assertThat(textSet(mapper.valueToTree(List.of("a", "a")))).isNull();
        assertThat(textSet(mapper.valueToTree(List.of("a", "b")))).containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void scopeMatchersShortCircuitOnEachBoundaryAndAcceptExactCoordinates() {
        ObjectNode tenantScope = object(Map.of(
                "tenantId", scope.tenantId(),
                "projectId", scope.projectId().toString(),
                "workspaceId", scope.workspaceId().toString()
        ));
        assertThat(matchesTenant(null)).isFalse();
        assertThat(matchesTenant(mapper.valueToTree("scope"))).isFalse();
        assertThat(matchesTenant(object(Map.of("tenantId", "other")))).isFalse();
        assertThat(matchesTenant(object(Map.of(
                "tenantId", scope.tenantId(), "projectId", UUID.randomUUID().toString())))).isFalse();
        assertThat(matchesTenant(object(Map.of(
                "tenantId", scope.tenantId(), "projectId", scope.projectId().toString(),
                "workspaceId", UUID.randomUUID().toString())))).isFalse();
        assertThat(matchesTenant(tenantScope)).isTrue();

        ObjectNode taskScope = object(Map.of(
                "workspaceId", scope.workspaceId().toString(),
                "taskBoardId", scope.taskBoardId().toString(),
                "taskId", scope.taskId().toString()
        ));
        assertThat(matchesTask(null)).isFalse();
        assertThat(matchesTask(mapper.valueToTree("scope"))).isFalse();
        assertThat(matchesTask(object(Map.of("workspaceId", UUID.randomUUID().toString())))).isFalse();
        assertThat(matchesTask(object(Map.of(
                "workspaceId", scope.workspaceId().toString(), "taskBoardId", UUID.randomUUID().toString())))).isFalse();
        assertThat(matchesTask(object(Map.of(
                "workspaceId", scope.workspaceId().toString(), "taskBoardId", scope.taskBoardId().toString(),
                "taskId", UUID.randomUUID().toString())))).isFalse();
        assertThat(matchesTask(taskScope)).isTrue();

        ObjectNode j6 = tenantScope.deepCopy();
        j6.put("taskBoardId", scope.taskBoardId().toString());
        j6.put("taskId", scope.taskId().toString());
        j6.put("sessionId", SESSION.toString());
        assertThat(matchesJ6(j6, null)).isFalse();
        assertThat(matchesJ6(j6, UUID.randomUUID())).isFalse();
        assertThat(matchesJ6(j6, SESSION)).isTrue();
    }

    @Test
    void j6TimelineRequiresEveryTimestampAndExactMonotonicOrdering() {
        Timeline baseline = timeline();
        assertThat(validTimeline(baseline, baseline.asOf())).isTrue();
        assertThat(validTimeline(baseline, null)).isFalse();

        Timeline missing = timeline();
        missing.issuance().remove("issuedAt");
        assertThat(validTimeline(missing, missing.asOf())).isFalse();

        assertInvalidTimeline("issued-created", timeline -> timeline.issuedEnvelope().put("createdAt", "2026-01-01T00:00:01Z"));
        assertInvalidTimeline("issuance-expiry", timeline -> timeline.issuance().put("expiresAt", "2025-12-31T23:59:59Z"));
        assertInvalidTimeline("issuance-after-retention", timeline -> timeline.issuance().put("expiresAt", "2026-01-02T00:00:00Z"));
        assertInvalidTimeline("issuance-verified-before", timeline -> timeline.issuanceVerification().put("verifiedAt", "2025-12-31T23:59:59Z"));
        assertInvalidTimeline("issuance-verification-expired", timeline -> timeline.issuanceVerification().put("expiresAt", "2026-01-01T00:05:00Z"));
        assertInvalidTimeline("cleanup-created", timeline -> timeline.cleanupEnvelope().put("createdAt", "2026-01-01T02:00:01Z"));
        assertInvalidTimeline("cleanup-before-issued", timeline -> timeline.cleanupClaim().put("cleanedAt", "2025-12-31T23:00:00Z"));
        assertInvalidTimeline("cleanup-after-retention", timeline -> timeline.cleanupClaim().put("cleanedAt", "2026-01-02T00:00:00Z"));
        assertInvalidTimeline("cleanup-verified-before", timeline -> timeline.cleanupVerification().put("verifiedAt", "2026-01-01T01:00:00Z"));
        assertInvalidTimeline("cleanup-verification-expired", timeline -> timeline.cleanupVerification().put("expiresAt", "2026-01-01T02:05:00Z"));
        assertInvalidTimeline("retention-mismatch", timeline -> timeline.issuedEnvelope().put("retentionExpiresAt", "2026-01-01T04:00:00Z"));

        Timeline future = timeline();
        assertThat(validTimeline(future, Instant.parse("2025-12-31T23:00:00Z"))).isFalse();
    }

    @Test
    void parsingRouteAndSourceContractLookupCoverAllAlternatives() throws Exception {
        assertThat((JsonNode) invoke("parse", new Class<?>[]{String.class}, "{\"ok\":true}"))
                .isEqualTo(object("ok", true));
        assertThatThrownBy(() -> invoke("parse", new Class<?>[]{String.class}, "not-json"))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J7_RELEASE_LEDGER_JSON_INVALID");

        Map<JourneySource, String> routes = Map.of(
                JourneySource.J1_REQUIREMENTS, "J1_REQUIREMENTS_TO_TESTS",
                JourneySource.J2_REGRESSION, "J2_IMPACT_REGRESSION",
                JourneySource.J3_DEFECT_RETEST, "J3_FAILURE_TRIAGE",
                JourneySource.J4_EXPLORATORY_UI, "J4_EXPLORATORY_UI",
                JourneySource.J5_SECURITY, "J5_SECURITY_REVIEW",
                JourneySource.J6_TEST_DATA, "J6_TEST_DATA"
        );
        routes.forEach((source, route) -> assertThat((String) invoke(
                "expectedRoute", new Class<?>[]{JourneySource.class}, source)).isEqualTo(route));

        Field contractsField = ReleaseEvidenceSelectionRegistry.class.getDeclaredField("SOURCE_CONTRACTS");
        contractsField.setAccessible(true);
        Map<?, ?> contracts = (Map<?, ?>) contractsField.get(null);
        Object sourceContract = contracts.values().iterator().next();
        Method find = sourceContract.getClass().getDeclaredMethod("find", String.class);
        Method byType = sourceContract.getClass().getDeclaredMethod("byType", String.class);
        find.setAccessible(true);
        byType.setAccessible(true);
        assertThat(find.invoke(sourceContract, "unknown")).isNull();
        assertThatThrownBy(() -> {
            try {
                byType.invoke(sourceContract, "unknown");
            } catch (InvocationTargetException error) {
                throw error.getCause();
            }
        }).isInstanceOf(SecurityException.class)
                .hasMessage("J7_RELEASE_ARTIFACT_TYPE_UNEXPECTED");

        assertThatThrownBy(() -> ReleaseEvidenceSelectionRegistry.sourceWatermark(
                UUID.randomUUID(), "bad", UUID.randomUUID(), HASH))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ledgerValidationExercisesEveryIndependentHashScopeProvenanceAndDocumentGuard() {
        LedgerFixture fixture = ledgerFixture();
        assertThatCode(() -> validateLedger(fixture.values(), fixture.query()))
                .doesNotThrowAnyException();

        List<RowMutation> mutations = List.of(
                row("negative content size", "J7_RELEASE_LEDGER_HASH_INVALID",
                        values -> values.put("contentSize", -1L)),
                row("content size mismatch", "J7_RELEASE_LEDGER_HASH_INVALID",
                        values -> values.put("contentSize", (long) values.get("contentSize") + 1)),
                row("content hash", "J7_RELEASE_LEDGER_HASH_INVALID",
                        values -> values.put("contentHash", HASH)),
                row("receipt digest", "J7_RELEASE_LEDGER_HASH_INVALID",
                        values -> values.put("receiptDigest", HASH)),
                row("input hash", "J7_RELEASE_LEDGER_HASH_INVALID",
                        values -> values.put("stepInputHash", HASH)),
                row("selection binding", "J7_RELEASE_LEDGER_HASH_INVALID",
                        values -> values.put("boundSelectionHash", "d".repeat(64))),
                row("receipt set binding", "J7_RELEASE_LEDGER_HASH_INVALID",
                        values -> values.put("currentRunReceiptSetHash", "d".repeat(64))),

                row("selection workspace", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("selectionWorkspaceId", UUID.randomUUID())),
                row("selection board", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("selectionBoardId", UUID.randomUUID())),
                row("selection task", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("selectionTaskId", UUID.randomUUID())),
                row("selection tenant", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("selectionTenantId", "other")),
                row("selection project", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("selectionProjectId", UUID.randomUUID())),
                row("source revision", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("boundSourceRevision", "e".repeat(40))),
                row("bound route", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("boundRouteJourney", "J2_IMPACT_REGRESSION")),
                row("execution kind", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceRunExecutionKind", "SINGLE")),
                row("run route", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceRunRouteJourney", "J2_IMPACT_REGRESSION")),
                row("run board", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceRunBoardId", UUID.randomUUID())),
                row("run tenant", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceRunTenantId", "other")),
                row("run project", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceRunProjectId", UUID.randomUUID())),
                row("run session", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceRunSessionId", UUID.randomUUID())),
                row("task board", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceTaskBoardId", UUID.randomUUID())),
                row("task status", "J7_RELEASE_LEDGER_SCOPE_INVALID",
                        values -> values.put("sourceTaskStatus", "FAILED")),

                row("artifact workspace", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactWorkspaceId", UUID.randomUUID())),
                row("artifact board", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactBoardId", UUID.randomUUID())),
                row("artifact run", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactRunId", UUID.randomUUID())),
                row("artifact step", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactStepId", UUID.randomUUID())),
                row("artifact task", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactTaskId", UUID.randomUUID())),
                row("artifact tenant", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactTenantId", "other")),
                row("artifact project", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactProjectId", UUID.randomUUID())),
                row("artifact session", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("artifactSessionId", UUID.randomUUID())),
                row("receipt run", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptRunId", UUID.randomUUID())),
                row("receipt step", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptStepId", UUID.randomUUID())),
                row("receipt task", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptTaskId", UUID.randomUUID())),
                row("receipt board", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptBoardId", UUID.randomUUID())),
                row("receipt fence", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptFencingToken", 4L)),
                row("receipt capability", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptCapabilityId", "qa.other")),
                row("receipt capability version", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptCapabilityVersion", "2")),
                row("receipt input", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptInputHash", HASH)),
                row("receipt outcome", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptOutcome", "FAILED")),
                row("receipt exit", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("receiptExitCode", 1)),
                row("run starts after artifact", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("sourceRunStartedAt", Instant.parse("2026-01-01T00:01:01Z"))),
                row("artifact after verification", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("createdAt", Instant.parse("2026-01-01T00:02:01Z"))),
                row("verification after snapshot", "J7_RELEASE_LEDGER_PROVENANCE_INVALID",
                        values -> values.put("verifiedAt", Instant.parse("2026-01-01T00:03:01Z")))
        );
        mutations.forEach(mutation -> assertInvalidLedger(fixture, mutation));

        assertInvalidDocument(fixture, "non object", mapper.valueToTree("wrapper"));
        ObjectNode extra = fixture.wrapper().deepCopy();
        extra.put("extra", true);
        assertInvalidDocument(fixture, "extra field", extra);
        ObjectNode schema = fixture.wrapper().deepCopy();
        schema.put("schemaVersion", "workspace-step-artifact-v2");
        assertInvalidDocument(fixture, "schema", schema);
        ObjectNode artifactType = fixture.wrapper().deepCopy();
        artifactType.put("artifactType", "j1.other");
        assertInvalidDocument(fixture, "artifact type", artifactType);
        ObjectNode summary = fixture.wrapper().deepCopy();
        summary.put("summary", " ");
        assertInvalidDocument(fixture, "summary", summary);
        ObjectNode value = fixture.wrapper().deepCopy();
        value.put("value", "not-an-object");
        assertInvalidDocument(fixture, "value", value);
    }

    @Test
    void receiptValidationExercisesEnvelopeCapabilityClaimAndVerifierBoundaries() {
        LedgerFixture fixture = ledgerFixture();
        assertThatCode(() -> validateReceipt(
                fixture.values(), fixture.receipt(), fixture.claims()))
                .doesNotThrowAnyException();

        List<ReceiptMutation> receiptMutations = List.of(
                receipt("extra field", material -> material.receipt().put("extra", true)),
                receipt("schema", material -> material.receipt().put("schemaVersion", "2.0")),
                receipt("receipt id", material -> material.receipt().put("receiptId", UUID.randomUUID().toString())),
                receipt("workspace", material -> material.receipt().put("workspaceId", UUID.randomUUID().toString())),
                receipt("board", material -> material.receipt().put("boardId", UUID.randomUUID().toString())),
                receipt("run", material -> material.receipt().put("runId", UUID.randomUUID().toString())),
                receipt("step", material -> material.receipt().put("stepId", UUID.randomUUID().toString())),
                receipt("task", material -> material.receipt().put("taskId", UUID.randomUUID().toString())),
                receipt("tenant", material -> material.receipt().put("tenantId", "other")),
                receipt("project", material -> material.receipt().put("projectId", UUID.randomUUID().toString())),
                receipt("session", material -> material.receipt().put("sessionId", UUID.randomUUID().toString())),
                receipt("worker", material -> material.receipt().put("workerId", "other")),
                receipt("missing fence", material -> material.receipt().remove("fencingToken")),
                receipt("different fence", material -> material.receipt().put("fencingToken", 4L)),
                receipt("negative fence", material -> {
                    material.values().put("receiptFencingToken", -1L);
                    material.receipt().put("fencingToken", -1L);
                }),
                receipt("capability id", material -> material.receipt().put("capabilityId", "qa.other")),
                receipt("capability version", material -> material.receipt().put("capabilityVersion", "2")),
                receipt("input", material -> material.receipt().put("inputHash", HASH)),
                receipt("output", material -> material.receipt().put("outputHash", HASH)),
                receipt("outcome", material -> material.receipt().put("outcome", "FAILED")),
                receipt("missing exit", material -> material.receipt().remove("exitCode")),
                receipt("different exit", material -> material.receipt().put("exitCode", 1)),
                receipt("untrusted row verifier", material -> {
                    material.values().put("verifierId", "other");
                    material.receipt().put("verifierId", "other");
                }),
                receipt("receipt verifier", material -> material.receipt().put("verifierId", "other")),
                receipt("verification evidence", material -> material.receipt().put("verificationEvidenceHash", HASH)),
                receipt("missing verification time", material -> material.receipt().remove("verifiedAt")),
                receipt("different verification time",
                        material -> material.receipt().put("verifiedAt", "2026-01-01T00:02:01Z"))
        );
        receiptMutations.forEach(mutation -> assertInvalidReceipt(fixture, mutation));

        assertReceiptFailure(fixture, fixture.receipt(), mapper.valueToTree("claims"),
                "claims not array", "J7_RELEASE_LEDGER_RECEIPT_INVALID");
        ArrayNode empty = mapper.createArrayNode();
        assertReceiptFailure(fixture, withClaims(fixture.receipt(), empty), empty,
                "claims empty", "J7_RELEASE_LEDGER_RECEIPT_INVALID");
        ArrayNode excessive = mapper.createArrayNode();
        for (int index = 0; index < 257; index++) excessive.add(fixture.claims().get(0));
        assertReceiptFailure(fixture, withClaims(fixture.receipt(), excessive), excessive,
                "claims excessive", "J7_RELEASE_LEDGER_RECEIPT_INVALID");

        List<ReceiptMutation> claimMutations = List.of(
                receipt("claim extra field", material -> claim(material).put("extra", true)),
                receipt("claim id", material -> claim(material).put("artifactId", "bad")),
                receipt("claim missing type", material -> claim(material).remove("artifactType")),
                receipt("claim invalid type", material -> claim(material).put("artifactType", "bad/type")),
                receipt("claim hash", material -> claim(material).put("contentHash", "bad")),
                receipt("claim negative size", material -> claim(material).put("size", -1L)),
                receipt("claim missing verification", material -> claim(material).remove("verificationId")),
                receipt("claim blank verification", material -> claim(material).put("verificationId", " ")),
                receipt("claim long verification", material -> claim(material).put("verificationId", "x".repeat(161))),
                receipt("claim mismatched verification", material -> claim(material).put("verificationId", "workspace-artifact:other"))
        );
        claimMutations.forEach(mutation -> assertClaimInvalid(fixture, mutation));

        ReceiptMaterial duplicate = material(fixture);
        duplicate.claims().add(duplicate.claims().get(0).deepCopy());
        duplicate.receipt().set("artifacts", duplicate.claims().deepCopy());
        assertReceiptFailure(duplicate.values(), duplicate.receipt(), duplicate.claims(),
                "duplicate claim", "J7_RELEASE_LEDGER_CLAIM_INVALID");

        ReceiptMaterial untrusted = material(fixture);
        untrusted.values().put("receiptCapabilityId", "qa.unknown");
        untrusted.receipt().put("capabilityId", "qa.unknown");
        assertReceiptFailure(untrusted.values(), untrusted.receipt(), untrusted.claims(),
                "untrusted capability", "J7_RELEASE_LEDGER_RECEIPT_CAPABILITY_UNTRUSTED");

        ReceiptMaterial notExact = material(fixture);
        claim(notExact).put("artifactType", "j1.other");
        notExact.receipt().set("artifacts", notExact.claims().deepCopy());
        assertReceiptFailure(notExact.values(), notExact.receipt(), notExact.claims(),
                "claim not exact", "J7_RELEASE_LEDGER_CLAIM_NOT_EXACT");

        ReceiptMaterial notOutputBacked = material(fixture);
        notOutputBacked.values().put("receiptOutputHash", HASH);
        notOutputBacked.receipt().put("outputHash", HASH);
        assertReceiptFailure(notOutputBacked.values(), notOutputBacked.receipt(), notOutputBacked.claims(),
                "output not backed", "J7_RELEASE_LEDGER_CLAIM_NOT_EXACT");

        ReceiptMaterial invalidEvidence = material(fixture);
        invalidEvidence.values().put("verificationEvidenceHash", HASH);
        invalidEvidence.receipt().put("verificationEvidenceHash", HASH);
        assertReceiptFailure(invalidEvidence.values(), invalidEvidence.receipt(), invalidEvidence.claims(),
                "verifier evidence", "J7_RELEASE_LEDGER_VERIFIER_EVIDENCE_INVALID");
    }

    private String text(JsonNode node, String field) {
        return invoke("textValue", new Class<?>[]{JsonNode.class, String.class}, node, field);
    }

    private boolean nonBlank(JsonNode node) {
        return bool("nonBlankText", new Class<?>[]{JsonNode.class, String.class}, node, "value");
    }

    private boolean safeArtifactRef(String value) {
        return bool("safeArtifactRef", new Class<?>[]{String.class}, value);
    }

    private boolean sameDatabaseInstant(Instant stored, Instant encoded) {
        return bool("sameDatabaseInstant", new Class<?>[]{Instant.class, Instant.class}, stored, encoded);
    }

    private Integer integerValue(JsonNode node, String field) {
        return invoke("integerValue", new Class<?>[]{JsonNode.class, String.class}, node, field);
    }

    private Long longValue(JsonNode node, String field) {
        return invoke("longValue", new Class<?>[]{JsonNode.class, String.class}, node, field);
    }

    private Integer measured(JsonNode node) {
        return invoke("measuredBasisPoints", new Class<?>[]{JsonNode.class}, node);
    }

    private boolean basisPoints(int value) {
        return bool("basisPoints", new Class<?>[]{int.class}, value);
    }

    private boolean sameText(JsonNode left, JsonNode right) {
        return bool("sameText", new Class<?>[]{JsonNode.class, JsonNode.class}, left, right);
    }

    private boolean exactRevision(JsonNode node, String expected) {
        return bool("exactRevision", new Class<?>[]{JsonNode.class, String.class}, node, expected);
    }

    private boolean revisionValue(JsonNode node, String field) {
        return bool("revisionValue", new Class<?>[]{JsonNode.class, String.class}, node, field);
    }

    private Set<String> textSet(JsonNode node) {
        return invoke("textSet", new Class<?>[]{JsonNode.class}, node);
    }

    private boolean matchesTenant(JsonNode node) {
        return bool("matchesTenantProjectWorkspace", new Class<?>[]{JsonNode.class, ReleaseScope.class}, node, scope);
    }

    private boolean matchesTask(JsonNode node) {
        return bool("matchesWorkspaceTaskScope", new Class<?>[]{JsonNode.class, ReleaseScope.class}, node, scope);
    }

    private boolean matchesJ6(JsonNode node, UUID sessionId) {
        return bool("matchesJ6Scope", new Class<?>[]{JsonNode.class, ReleaseScope.class, UUID.class}, node, scope, sessionId);
    }

    private boolean validTimeline(Timeline value, Instant asOf) {
        return bool(
                "validJ6Timeline",
                new Class<?>[]{JsonNode.class, JsonNode.class, JsonNode.class, JsonNode.class,
                        JsonNode.class, JsonNode.class, Instant.class},
                value.issuedEnvelope(), value.issuance(), value.issuanceVerification(),
                value.cleanupEnvelope(), value.cleanupClaim(), value.cleanupVerification(), asOf
        );
    }

    private void assertInvalidTimeline(String label, java.util.function.Consumer<Timeline> mutation) {
        Timeline value = timeline();
        mutation.accept(value);
        assertThat(validTimeline(value, value.asOf())).as(label).isFalse();
    }

    private Timeline timeline() {
        ObjectNode issuedEnvelope = object(Map.of(
                "createdAt", "2026-01-01T00:00:00Z",
                "retentionExpiresAt", "2026-01-01T03:00:00Z"
        ));
        ObjectNode issuance = object(Map.of(
                "issuedAt", "2026-01-01T00:00:00Z",
                "expiresAt", "2026-01-01T01:00:00Z"
        ));
        ObjectNode issuanceVerification = object(Map.of(
                "verifiedAt", "2026-01-01T00:10:00Z",
                "expiresAt", "2026-01-01T02:00:00Z"
        ));
        ObjectNode cleanupEnvelope = object(Map.of(
                "createdAt", "2026-01-01T02:00:00Z",
                "retentionExpiresAt", "2026-01-01T03:00:00Z"
        ));
        ObjectNode cleanupClaim = object("cleanedAt", "2026-01-01T02:00:00Z");
        ObjectNode cleanupVerification = object(Map.of(
                "verifiedAt", "2026-01-01T02:10:00Z",
                "expiresAt", "2026-01-01T02:30:00Z"
        ));
        return new Timeline(
                issuedEnvelope, issuance, issuanceVerification, cleanupEnvelope,
                cleanupClaim, cleanupVerification, Instant.parse("2026-01-01T02:20:00Z")
        );
    }

    private ObjectNode object(String key, Object value) {
        return object(Map.of(key, value));
    }

    private ObjectNode object(Map<String, ?> values) {
        return mapper.valueToTree(values);
    }

    private LedgerFixture ledgerFixture() {
        RequiredCapability capability = WorkspaceRouteCapabilities.REQUIREMENT_ANALYSIS;
        UUID selectionId = UUID.randomUUID();
        UUID captureId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID sourceTaskId = UUID.randomUUID();
        UUID receiptId = UUID.randomUUID();
        String artifactType = "j1.coverage-matrix";
        String stepInputPayload = json(object("input", true));
        String stepInputHash = sha(stepInputPayload);
        ObjectNode wrapper = object(Map.of(
                "schemaVersion", "workspace-step-artifact-v1",
                "artifactType", artifactType,
                "summary", "verified evidence",
                "value", object("verified", true)
        ));
        String payload = json(wrapper);
        String contentHash = sha(payload);
        ArrayNode claims = mapper.createArrayNode();
        claims.add(object(Map.of(
                "artifactId", artifactId.toString(),
                "artifactType", artifactType,
                "contentHash", contentHash,
                "size", payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                "verificationId", "workspace-artifact:" + artifactId
        )));
        Instant startedAt = Instant.parse("2026-01-01T00:00:00Z");
        Instant createdAt = Instant.parse("2026-01-01T00:01:00Z");
        Instant verifiedAt = Instant.parse("2026-01-01T00:02:00Z");
        Instant asOf = Instant.parse("2026-01-01T00:03:00Z");
        String verifier = "workspace-execution-artifact-store-v1";
        String evidenceHash = sha(String.join("|",
                verifier,
                capability.versionedId(),
                receiptId.toString(),
                scope.workspaceId().toString(),
                scope.taskBoardId().toString(),
                runId.toString(),
                stepId.toString(),
                sourceTaskId.toString(),
                scope.tenantId(),
                scope.projectId().toString(),
                SESSION.toString(),
                stepInputHash,
                contentHash,
                artifactId + ":" + contentHash
        ));
        ObjectNode receipt = object(Map.ofEntries(
                Map.entry("schemaVersion", "1.0"),
                Map.entry("receiptId", receiptId.toString()),
                Map.entry("workspaceId", scope.workspaceId().toString()),
                Map.entry("boardId", scope.taskBoardId().toString()),
                Map.entry("runId", runId.toString()),
                Map.entry("stepId", stepId.toString()),
                Map.entry("taskId", sourceTaskId.toString()),
                Map.entry("tenantId", scope.tenantId()),
                Map.entry("projectId", scope.projectId().toString()),
                Map.entry("sessionId", SESSION.toString()),
                Map.entry("workerId", "worker-1"),
                Map.entry("fencingToken", 3L),
                Map.entry("capabilityId", capability.id()),
                Map.entry("capabilityVersion", Integer.toString(capability.version())),
                Map.entry("inputHash", stepInputHash),
                Map.entry("outputHash", contentHash),
                Map.entry("outcome", "SUCCEEDED"),
                Map.entry("exitCode", 0),
                Map.entry("artifacts", claims),
                Map.entry("verifierId", verifier),
                Map.entry("verificationEvidenceHash", evidenceHash),
                Map.entry("verifiedAt", verifiedAt.toString())
        ));
        String receiptJson = json(receipt);
        Map<String, Object> values = new HashMap<>();
        values.put("selectionId", selectionId);
        values.put("selectionHash", HASH);
        values.put("selectionWorkspaceId", scope.workspaceId());
        values.put("selectionBoardId", scope.taskBoardId());
        values.put("selectionTaskId", scope.taskId());
        values.put("selectionTenantId", scope.tenantId());
        values.put("selectionProjectId", scope.projectId());
        values.put("selectionSessionId", SESSION);
        values.put("captureId", captureId);
        values.put("boundSelectionHash", HASH);
        values.put("sourceRunId", runId);
        values.put("boundRouteJourney", "J1_REQUIREMENTS_TO_TESTS");
        values.put("boundSourceRevision", scope.sourceRevision());
        values.put("runReceiptSetHash", "c".repeat(64));
        values.put("currentRunReceiptSetHash", "c".repeat(64));
        values.put("sourceRunBoardId", scope.taskBoardId());
        values.put("sourceRunRouteJourney", "J1_REQUIREMENTS_TO_TESTS");
        values.put("sourceRunExecutionKind", "ROUTE");
        values.put("sourceRunTenantId", scope.tenantId());
        values.put("sourceRunProjectId", scope.projectId());
        values.put("sourceRunSessionId", SESSION);
        values.put("sourceRunStartedAt", startedAt);
        values.put("artifactId", artifactId);
        values.put("artifactType", artifactType);
        values.put("contentHash", contentHash);
        values.put("contentSize", (long) payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        values.put("payloadJson", payload);
        values.put("createdAt", createdAt);
        values.put("artifactWorkspaceId", scope.workspaceId());
        values.put("artifactBoardId", scope.taskBoardId());
        values.put("artifactRunId", runId);
        values.put("artifactStepId", stepId);
        values.put("artifactTaskId", sourceTaskId);
        values.put("artifactTenantId", scope.tenantId());
        values.put("artifactProjectId", scope.projectId());
        values.put("artifactSessionId", SESSION);
        values.put("sourceStepId", stepId);
        values.put("stepKey", "requirement-analysis");
        values.put("sourceTaskId", sourceTaskId);
        values.put("stepCapabilityId", capability.id());
        values.put("stepCapabilityVersion", Integer.toString(capability.version()));
        values.put("stepInputPayloadJson", stepInputPayload);
        values.put("stepInputHash", stepInputHash);
        values.put("sourceTaskBoardId", scope.taskBoardId());
        values.put("sourceTaskStatus", "SUCCEEDED");
        values.put("sourceTaskClaimVersion", 3L);
        values.put("receiptId", receiptId);
        values.put("receiptDigest", sha(receiptJson));
        values.put("receiptJson", receiptJson);
        values.put("artifactsJson", json(claims));
        values.put("receiptRunId", runId);
        values.put("receiptStepId", stepId);
        values.put("receiptTaskId", sourceTaskId);
        values.put("receiptBoardId", scope.taskBoardId());
        values.put("receiptWorkerId", "worker-1");
        values.put("receiptFencingToken", 3L);
        values.put("receiptCapabilityId", capability.id());
        values.put("receiptCapabilityVersion", Integer.toString(capability.version()));
        values.put("receiptInputHash", stepInputHash);
        values.put("receiptOutputHash", contentHash);
        values.put("receiptOutcome", "SUCCEEDED");
        values.put("receiptExitCode", 0);
        values.put("verifierId", verifier);
        values.put("verificationEvidenceHash", evidenceHash);
        values.put("verifiedAt", verifiedAt);
        return new LedgerFixture(values, wrapper, receipt, claims,
                new EvidenceQuery(scope, asOf, "policy-v1", HASH));
    }

    private RowMutation row(String label, String code, Consumer<Map<String, Object>> change) {
        return new RowMutation(label, code, change);
    }

    private ReceiptMutation receipt(String label, Consumer<ReceiptMaterial> change) {
        return new ReceiptMutation(label, change);
    }

    private void assertInvalidLedger(LedgerFixture fixture, RowMutation mutation) {
        Map<String, Object> values = new HashMap<>(fixture.values());
        mutation.change().accept(values);
        assertThatThrownBy(() -> validateLedger(values, fixture.query()))
                .as(mutation.label())
                .isInstanceOf(SecurityException.class)
                .hasMessage(mutation.code());
    }

    private void assertInvalidDocument(LedgerFixture fixture, String label, JsonNode wrapper) {
        Map<String, Object> values = new HashMap<>(fixture.values());
        String payload = json(wrapper);
        values.put("payloadJson", payload);
        values.put("contentSize", (long) payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        values.put("contentHash", sha(payload));
        assertThatThrownBy(() -> validateLedger(values, fixture.query()))
                .as(label)
                .isInstanceOf(SecurityException.class)
                .hasMessage("J7_RELEASE_LEDGER_DOCUMENT_INVALID");
    }

    private void assertInvalidReceipt(LedgerFixture fixture, ReceiptMutation mutation) {
        ReceiptMaterial material = material(fixture);
        mutation.change().accept(material);
        material.receipt().set("artifacts", material.claims().deepCopy());
        assertReceiptFailure(material.values(), material.receipt(), material.claims(),
                mutation.label(), "J7_RELEASE_LEDGER_RECEIPT_INVALID");
    }

    private void assertClaimInvalid(LedgerFixture fixture, ReceiptMutation mutation) {
        ReceiptMaterial material = material(fixture);
        mutation.change().accept(material);
        material.receipt().set("artifacts", material.claims().deepCopy());
        assertReceiptFailure(material.values(), material.receipt(), material.claims(),
                mutation.label(), "J7_RELEASE_LEDGER_CLAIM_INVALID");
    }

    private ReceiptMaterial material(LedgerFixture fixture) {
        return new ReceiptMaterial(
                new HashMap<>(fixture.values()),
                fixture.receipt().deepCopy(),
                fixture.claims().deepCopy());
    }

    private ObjectNode claim(ReceiptMaterial material) {
        return (ObjectNode) material.claims().get(0);
    }

    private ObjectNode withClaims(ObjectNode receipt, JsonNode claims) {
        ObjectNode result = receipt.deepCopy();
        result.set("artifacts", claims);
        return result;
    }

    private void assertReceiptFailure(
            LedgerFixture fixture,
            JsonNode receipt,
            JsonNode claims,
            String label,
            String code
    ) {
        assertReceiptFailure(fixture.values(), receipt, claims, label, code);
    }

    private void assertReceiptFailure(
            Map<String, Object> values,
            JsonNode receipt,
            JsonNode claims,
            String label,
            String code
    ) {
        assertThatThrownBy(() -> validateReceipt(values, receipt, claims))
                .as(label)
                .isInstanceOf(SecurityException.class)
                .hasMessage(code);
    }

    private void validateLedger(Map<String, Object> values, EvidenceQuery query) {
        Class<?> rowType = ledgerType();
        invoke("validateLedgerArtifact",
                new Class<?>[]{JourneySource.class, EvidenceQuery.class, rowType},
                JourneySource.J1_REQUIREMENTS, query, ledgerRow(rowType, values));
    }

    private void validateReceipt(Map<String, Object> values, JsonNode receipt, JsonNode claims) {
        Class<?> rowType = ledgerType();
        invoke("validateReceiptDocument",
                new Class<?>[]{rowType, JsonNode.class, JsonNode.class},
                ledgerRow(rowType, values), receipt, claims);
    }

    private Class<?> ledgerType() {
        return java.util.Arrays.stream(ReleaseEvidenceSelectionRegistry.class.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals("LedgerArtifact"))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private Object ledgerRow(Class<?> rowType, Map<String, Object> values) {
        return mock((Class) rowType, invocation -> {
            String name = invocation.getMethod().getName();
            if (values.containsKey(name)) return values.get(name);
            return org.mockito.Answers.RETURNS_DEFAULTS.answer(invocation);
        });
    }

    private String json(JsonNode value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private String sha(String value) {
        return invoke("sha256", new Class<?>[]{String.class}, value);
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = ReleaseEvidenceSelectionRegistry.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(registry, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private record Timeline(
            ObjectNode issuedEnvelope,
            ObjectNode issuance,
            ObjectNode issuanceVerification,
            ObjectNode cleanupEnvelope,
            ObjectNode cleanupClaim,
            ObjectNode cleanupVerification,
            Instant asOf
    ) { }

    private record LedgerFixture(
            Map<String, Object> values,
            ObjectNode wrapper,
            ObjectNode receipt,
            ArrayNode claims,
            EvidenceQuery query
    ) { }

    private record RowMutation(
            String label,
            String code,
            Consumer<Map<String, Object>> change
    ) { }

    private record ReceiptMaterial(
            Map<String, Object> values,
            ObjectNode receipt,
            ArrayNode claims
    ) { }

    private record ReceiptMutation(
            String label,
            Consumer<ReceiptMaterial> change
    ) { }
}
