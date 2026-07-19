package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AgentRuntimeRagServiceBoundaryTest {

    private static final UUID TEST_CASE_ID = UUID.fromString("114830ce-6bb5-43db-811a-01d9cc0c4db0");
    private AgentRuntimeRagService service;

    @BeforeEach
    void setUp() {
        service = new AgentRuntimeRagService(mock(FastRagAnswerService.class));
    }

    @Test
    void optionalConstructorAcceptsAbsentOptionalContainers() {
        AgentRuntimeRagService nullOptionals = new AgentRuntimeRagService(
            mock(FastRagAnswerService.class), null, null, null
        );

        assertThat(nullOptionals).isNotNull();
    }

    @Test
    void scalarHelpersCoverNullBlankMissAndHitBoundaries() {
        assertThat(this.<Boolean>invoke("hasText", types(String.class), (Object) null)).isFalse();
        assertThat(this.<Boolean>invoke("hasText", types(String.class), " ")).isFalse();
        assertThat(this.<Boolean>invoke("hasText", types(String.class), "value")).isTrue();

        assertThat(containsAny(null, "x")).isFalse();
        assertThat(containsAny("text", (String[]) null)).isFalse();
        assertThat(containsAny("text", null, " ", "absent")).isFalse();
        assertThat(containsAny("text", "absent", "ext")).isTrue();

        assertThat(this.<String>invoke("normalizeTmsSearchQuery", types(String.class), (Object) null)).isEmpty();
        assertThat(this.<String>invoke("normalizeTmsSearchQuery", types(String.class), " ")).isEmpty();
        assertThat(this.<String>invoke("normalizeTmsSearchQuery", types(String.class), "test a Useful-token"))
            .isEqualTo("useful token");

        assertThat(this.<String>invoke("formatTitleList", types(List.class, String.class), null, "query"))
            .contains("TMS");
        assertThat(this.<String>invoke("formatTitleList", types(List.class, String.class), List.of(), "query"))
            .contains("TMS");
        assertThat(this.<String>invoke("formatTitleList", types(List.class, String.class),
            List.of("First", "Second"), "query")).isEqualTo("1. First\n2. Second");

        assertThat(firstNonBlank((String[]) null)).isNull();
        assertThat(firstNonBlank(null, " ")).isNull();
        assertThat(firstNonBlank(null, "value", "later")).isEqualTo("value");
        assertThat(this.<String>invoke("nullToEmpty", types(String.class), (Object) null)).isEmpty();
        assertThat(this.<String>invoke("nullToEmpty", types(String.class), "value")).isEqualTo("value");
    }

    @Test
    void collectionAndBuilderHelpersIgnoreMissingValuesAndAppendPresentValues() {
        List<String> candidates = new ArrayList<>();
        invoke("addCandidate", types(List.class, Object.class), candidates, null);
        invoke("addCandidate", types(List.class, Object.class), candidates, " ");
        invoke("addCandidate", types(List.class, Object.class), candidates, 42);
        assertThat(candidates).containsExactly("42");

        Map<String, Object> values = new LinkedHashMap<>();
        invoke("putIfPresent", types(Map.class, String.class, Object.class), values, "missing", null);
        invoke("putIfPresent", types(Map.class, String.class, Object.class), values, "present", "value");
        assertThat(values).containsExactly(Map.entry("present", "value"));

        StringBuilder builder = new StringBuilder("start");
        invoke("appendLine", types(StringBuilder.class, String.class, Object.class), builder, "Null", null);
        invoke("appendLine", types(StringBuilder.class, String.class, Object.class), builder, "Blank", " ");
        invoke("appendLine", types(StringBuilder.class, String.class, Object.class), builder, "Value", 7);
        invoke("appendInline", types(StringBuilder.class, String.class, Object.class), builder, "Null", null);
        invoke("appendInline", types(StringBuilder.class, String.class, Object.class), builder, "Blank", " ");
        invoke("appendInline", types(StringBuilder.class, String.class, Object.class), builder, "Value", "text");
        assertThat(builder).hasToString("start\nValue: 7 | Value: text");
    }

    @Test
    void uuidHelpersDistinguishNullUrisPathsSingleAndAmbiguousValues() {
        assertThat(singleUuidValue(null)).isEmpty();
        assertThat(singleUuidValue(" ")).isEmpty();
        assertThat(singleUuidValue(TEST_CASE_ID.toString())).contains(TEST_CASE_ID);
        assertThat(singleUuidValue(TEST_CASE_ID + " and " + UUID.randomUUID())).isEmpty();

        assertThat(tmsReferenceId(null)).isEmpty();
        assertThat(tmsReferenceId(" ")).isEmpty();
        assertThat(tmsReferenceId("tms:test-case:" + TEST_CASE_ID)).contains(TEST_CASE_ID);
        assertThat(tmsReferenceId("http://localhost/api/v1/tms/test-cases/" + TEST_CASE_ID + "/view"))
            .contains(TEST_CASE_ID);
        assertThat(tmsReferenceId("prefix " + TEST_CASE_ID + " suffix")).contains(TEST_CASE_ID);
        assertThat(tmsReferenceId("no id")).isEmpty();

        assertThat(this.<Optional<UUID>>invoke("parseUuid", types(String.class), "not-a-uuid")).isEmpty();
        assertThat(this.<Optional<UUID>>invoke("parseUuid", types(String.class), TEST_CASE_ID.toString()))
            .contains(TEST_CASE_ID);
    }

    @Test
    void titleLookupClassifierRequiresEverySemanticPart() {
        assertThat(isTitleLookup(Map.of("intent", "test_case_title_lookup"), "anything")).isTrue();
        assertThat(isTitleLookup(Map.of(), " ")).isFalse();
        assertThat(isTitleLookup(Map.of(), "titles related feature")).isFalse();
        assertThat(isTitleLookup(Map.of(), "test related feature")).isFalse();
        assertThat(isTitleLookup(Map.of(), "test titles")).isFalse();
        assertThat(isTitleLookup(Map.of(), "test titles related feature")).isTrue();
    }

    @Test
    void titleLookupQueryExpansionCoversEmptyPlainAndDomainSpecificQueries() {
        assertThat(titleQueries(null)).isEmpty();
        assertThat(titleQueries("test titles related feature checkout")).contains("checkout");
        assertThat(titleQueries("card payment 3-D secure insufficient funds bank"))
            .contains(
                "card payment secure insufficient funds bank",
                "card payment secure insufficient funds",
                "card payment",
                "3-D Secure"
            )
            .anyMatch(value -> value.contains("funds"));

        Set<String> queries = new java.util.LinkedHashSet<>();
        invoke("addPaymentCardTitleLookupQueries", types(String.class, Set.class), null, queries);
        invoke("addPaymentCardTitleLookupQueries", types(String.class, Set.class), "card payment", null);
        invoke("addPaymentCardTitleLookupQueries", types(String.class, Set.class), "plain", queries);
        assertThat(queries).isEmpty();
    }

    @Test
    void referenceMatchingSupportsTypedAndMapPayloads() {
        AgentRuntimeDecisionArgumentsSnapshot noArguments = new AgentRuntimeDecisionArgumentsSnapshot(Map.of());
        assertThat(contextReference(noArguments, null)).isEmpty();
        assertThat(contextReference(noArguments, new AgentRuntimeState(null, null, null, List.of(), 0))).isEmpty();

        AgentContextReference other = new AgentContextReference(
            "other", AgentContextReferenceType.KNOWLEDGE_PAGE, "scope", "source", "kb:source",
            "hash", "v1", "runtime", "ALLOWED", Map.of()
        );
        AgentContextReference tms = new AgentContextReference(
            "wanted", AgentContextReferenceType.TMS_TEST_CASE, "scope", TEST_CASE_ID.toString(),
            "tms:test-case:" + TEST_CASE_ID, "hash", "v1", "runtime", "ALLOWED", Map.of()
        );
        AgentRuntimeState typed = state("query", Map.of(
            AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY,
            new AgentContextReferences(List.of(other, tms), 2, false, "hash")
        ));
        assertThat(contextReference(noArguments, typed)).contains(TEST_CASE_ID);
        assertThat(contextReference(snapshot("contextReferenceId", "missing"), typed)).isEmpty();
        assertThat(contextReference(snapshot("referenceId", "wanted"), typed)).contains(TEST_CASE_ID);
        assertThat(contextReference(snapshot("sourceId", TEST_CASE_ID.toString()), typed)).contains(TEST_CASE_ID);
        assertThat(contextReference(snapshot("sourceUri", "tms:test-case:" + TEST_CASE_ID), typed))
            .contains(TEST_CASE_ID);

        assertThat(contextReference(noArguments, state("query", Map.of(
            AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, Map.of("references", "not-a-list")
        )))).isEmpty();
        List<Map<String, Object>> mapReferences = List.of(
            Map.of("type", "KNOWLEDGE_BASE", "sourceUri", "kb:source"),
            Map.of("type", "TMS_TEST_CASE", "referenceId", "map-ref", "sourceUri", "tms:test-case:" + TEST_CASE_ID)
        );
        AgentRuntimeState mapped = state("query", Map.of(
            AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, Map.of("references", mapReferences)
        ));
        assertThat(contextReference(snapshot("referenceId", "missing"), mapped)).isEmpty();
        assertThat(contextReference(snapshot("referenceId", "map-ref"), mapped)).contains(TEST_CASE_ID);
    }

    @Test
    void testCaseFormattingCoversAbsentAndPopulatedFieldsAndSteps() {
        TestCaseResponse empty = testCase(null, null, null, null, null, null, null, null, null, Map.of(), false);
        TestCaseResponse populated = testCase(
            TEST_CASE_ID, "Title", "Description", TestType.POSITIVE, Priority.HIGH, TestCaseStatus.DRAFT,
            "Precondition", List.of(
                new TestCaseStep(null, null, null, null),
                new TestCaseStep(2, "Action", "Data", "Expected")
            ), "Result", Map.of("account", "A"), true
        );

        assertThat(this.<List<Map<String, Object>>>invoke("stepDetails", types(List.class), (Object) null)).isEmpty();
        assertThat(this.<List<Map<String, Object>>>invoke("stepDetails", types(List.class), List.of())).isEmpty();
        assertThat(this.<List<Map<String, Object>>>invoke("stepDetails", types(List.class), populated.steps()))
            .hasSize(2);

        StringBuilder noSteps = new StringBuilder();
        invoke("appendSteps", types(StringBuilder.class, List.class), noSteps, null);
        invoke("appendSteps", types(StringBuilder.class, List.class), noSteps, List.of());
        assertThat(noSteps).isEmpty();

        String emptyFormat = invoke("formatTestCase", types(TestCaseResponse.class), empty);
        String populatedFormat = invoke("formatTestCase", types(TestCaseResponse.class), populated);
        assertThat(emptyFormat).isEqualTo("TMS test case content\nAutomated: false");
        assertThat(populatedFormat)
            .contains("Title: Title", "Steps:", "-. ", "2. Action", "testData: Data", "expected: Expected")
            .contains("Test data: {account=A}", "Automated: true");

        assertThat(this.<Map<String, Object>>invoke("testCaseDetails", types(TestCaseResponse.class), empty))
            .containsEntry("automated", false)
            .doesNotContainKey("id");
        assertThat(this.<Map<String, Object>>invoke("testCaseDetails", types(TestCaseResponse.class), populated))
            .containsEntry("id", TEST_CASE_ID)
            .containsEntry("automated", true)
            .containsEntry("testData", Map.of("account", "A"));

        assertThat(this.<Map<String, Object>>invoke("tmsObservationDetails",
            types(TestCaseResponse.class, String.class), empty, emptyFormat))
            .containsEntry("testCaseId", "")
            .containsEntry("sourceUri", "");
        assertThat(this.<Map<String, Object>>invoke("tmsObservationDetails",
            types(TestCaseResponse.class, String.class), populated, populatedFormat))
            .containsEntry("testCaseId", TEST_CASE_ID.toString());
    }

    private boolean containsAny(String value, String... candidates) {
        return invoke("containsAny", types(String.class, String[].class), value, candidates);
    }

    private String firstNonBlank(String... values) {
        return invoke("firstNonBlank", types(String[].class), (Object) values);
    }

    private Optional<UUID> singleUuidValue(Object value) {
        return invoke("singleUuidValue", types(Object.class), value);
    }

    private Optional<UUID> tmsReferenceId(String value) {
        return invoke("tmsReferenceId", types(String.class), value);
    }

    private boolean isTitleLookup(Map<String, Object> arguments, String query) {
        return invoke("isTmsTitleLookup", types(AgentRuntimeDecision.class, AgentRuntimeState.class),
            AgentRuntimeDecision.callRag(arguments, "reason"), state(query, Map.of()));
    }

    private List<String> titleQueries(String query) {
        return invoke("tmsTitleLookupQueries", types(String.class), query);
    }

    private Optional<UUID> contextReference(
        AgentRuntimeDecisionArgumentsSnapshot arguments,
        AgentRuntimeState state
    ) {
        return invoke("contextReferenceTestCaseId",
            types(AgentRuntimeDecisionArgumentsSnapshot.class, AgentRuntimeState.class), arguments, state);
    }

    private AgentRuntimeDecisionArgumentsSnapshot snapshot(String key, String value) {
        return new AgentRuntimeDecisionArgumentsSnapshot(Map.of(key, value));
    }

    private AgentRuntimeState state(String query, Map<String, Object> extraPayload) {
        UniversalRequest request = new UniversalRequest(
            query, UUID.randomUUID(), null, null, null, null, null, List.of(), List.of(),
            null, null, null, InteractionMode.AGENT
        );
        Map<String, Object> payload = new LinkedHashMap<>(extraPayload);
        payload.put("query", query);
        return new AgentRuntimeState(request, new AgentContext(request.sessionId(), "trace", payload), null, List.of(), 0);
    }

    private TestCaseResponse testCase(
        UUID id,
        String title,
        String description,
        TestType type,
        Priority priority,
        TestCaseStatus status,
        String preconditions,
        List<TestCaseStep> steps,
        String expectedResult,
        Map<String, Object> testData,
        boolean automated
    ) {
        OffsetDateTime now = id == null ? null : OffsetDateTime.parse("2026-01-01T00:00:00Z");
        return new TestCaseResponse(
            id, id, id, title, description, type, priority, status, preconditions, steps, expectedResult,
            testData, automated, id, id == null ? null : 1L, id == null ? null : 2L,
            id == null ? null : 3L, id == null ? null : 100, id == null ? null : "creator", now,
            id == null ? null : "updater", now, id == null ? null : "approver", now
        );
    }

    private static Class<?>[] types(Class<?>... types) {
        return types;
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentRuntimeRagService.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(service, arguments);
        } catch (InvocationTargetException error) {
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
