package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import com.svedentsov.qa.orchestration.runtime.mode.ModeDecisionPolicy;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ContextPacketAssemblerBoundaryTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String HASH = "a".repeat(64);
    private ContextPacketCodec codec;
    private ContextPacketLimitPolicy limits;
    private ContextPacketAssembler assembler;

    @BeforeEach
    void setUp() {
        codec = mock(ContextPacketCodec.class);
        limits = mock(ContextPacketLimitPolicy.class);
        when(limits.maxEvidence()).thenReturn(2);
        when(codec.canonicalBytes(any())).thenReturn(new byte[]{1});
        when(codec.sha256(any(byte[].class))).thenReturn(HASH);
        assembler = new ContextPacketAssembler(
            codec,
            limits,
            null,
            Clock.fixed(NOW, ZoneOffset.UTC),
            mock(OrchestrationIdSource.class)
        );
    }

    @Test
    void digestAndTextHelpersCoverNullBlankAndNormalizedValues() {
        assertThat(assembler.decisionDigest(null)).isEqualTo(HASH);
        assertThat(assembler.decisionDigest(AgentRuntimeDecision.controlledStop("stop"))).isEqualTo(HASH);
        assertThat(assembler.approvalDecisionDigest(null, null)).isEqualTo(HASH);
        assertThat(assembler.approvalDecisionDigest(AgentRuntimeDecision.callRag(Map.of("q", "v"), "why"),
            " model ")).isEqualTo(HASH);

        assertThat(this.<String>invoke("normalizedModelName", types(String.class), (Object) null)).isEqualTo("");
        assertThat(this.<String>invoke("normalizedModelName", types(String.class), " ")).isEqualTo("");
        assertThat(this.<String>invoke("normalizedModelName", types(String.class), " model ")).isEqualTo("model");
        assertThat(this.<String>invoke("text", types(Object.class), (Object) null)).isEqualTo("");
        assertThat(this.<String>invoke("text", types(Object.class), " value ")).isEqualTo("value");

        assertThatThrownBy(() -> invoke("requireText", types(String.class, String.class), null, "field"))
            .isInstanceOf(AgentContextPacketException.class);
        assertThatThrownBy(() -> invoke("requireText", types(String.class, String.class), " ", "field"))
            .isInstanceOf(AgentContextPacketException.class);
        assertThat(this.<String>invoke("requireText", types(String.class, String.class), " value ", "field"))
            .isEqualTo("value");

        assertThatThrownBy(() -> invoke("requireSha256", types(String.class, String.class), "bad", "digest"))
            .isInstanceOf(AgentContextPacketException.class);
        assertThat(this.<String>invoke("requireSha256", types(String.class, String.class), HASH.toUpperCase(), "digest"))
            .isEqualTo(HASH);

        assertThat(firstText(null, " ", " value ", "later")).isEqualTo("value");
        assertThat(firstText(null, " ")).isEqualTo("runtime action");
    }

    @Test
    void mapListAndSetHelpersKeepStableCleanValues() {
        assertThat(this.<Map<String, Object>>invoke("map", types(Object.class), "not-map")).isEmpty();
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put(1, "one");
        raw.put(null, "nil");
        assertThat(this.<Map<String, Object>>invoke("map", types(Object.class), raw))
            .containsEntry("1", "one")
            .containsEntry("null", "nil");

        assertThat(this.<List<String>>invoke("stringList", types(Object.class), "not-list")).isEmpty();
        assertThat(this.<List<String>>invoke("stringList", types(Object.class),
            Arrays.asList(null, " ", " one ", 2, "one"))).containsExactly("one", "2");

        assertThat(union(null, null)).isEmpty();
        assertThat(union(List.of("a", "b"), List.of("b", "c"))).containsExactly("a", "b", "c");
        assertThat(difference(null, null)).isEmpty();
        assertThat(difference(List.of("a", "b"), null)).containsExactly("a", "b");
        assertThat(difference(List.of("a", "b"), List.of("b"))).containsExactly("a");
        assertThat(sameSet(null, null)).isTrue();
        assertThat(sameSet(List.of("a", "b"), List.of("b", "a"))).isTrue();
        assertThat(sameSet(List.of("a"), List.of("b"))).isFalse();
    }

    @Test
    void payloadAndBoundSourcesCoverMissingTypedAndConvertedInputs() {
        assertThat(payload(null)).isEmpty();
        assertThat(payload(new AgentRuntimeState(null, null, null, List.of(), 0))).isEmpty();
        assertThat(payload(state(Map.of("key", "value"), null, List.of(), 0))).containsEntry("key", "value");

        assertThat(boundSources(state(Map.of(), null, List.of(), 0))).isEmpty();
        assertThat(boundSources(state(Map.of(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES, "bad"),
            null, List.of(), 0))).isEmpty();

        SourceHandle handle = sourceHandle();
        when(codec.convert(any(), eq(SourceHandle.class))).thenReturn(handle);
        assertThat(boundSources(state(Map.of(
            AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES, List.of(handle, Map.of("sourceId", "mapped"))
        ), null, List.of(), 0))).containsExactly(handle, handle);
    }

    @Test
    void committedEvidenceIdsIgnoreNonCollectionsDeduplicateBoundAndRejectInvalidIds() {
        assertThat(committedEvidence(null)).isEmpty();
        AgentRuntimeState nullObservations = mock(AgentRuntimeState.class);
        when(nullObservations.observations()).thenReturn(null);
        assertThat(committedEvidence(nullObservations)).isEmpty();

        AgentRuntimeObservation nullDetails = mock(AgentRuntimeObservation.class);
        when(nullDetails.details()).thenReturn(null);
        AgentRuntimeState mocked = mock(AgentRuntimeState.class);
        when(mocked.observations()).thenReturn(Arrays.asList(null, nullDetails));
        assertThat(committedEvidence(mocked)).isEmpty();

        assertThat(committedEvidence(state(Map.of(), null, List.of(observation("not-a-list")), 0))).isEmpty();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        assertThat(committedEvidence(state(Map.of(), null,
            List.of(observation(List.of(first, first.toString(), second, third))), 0)))
            .containsExactly(first, second);
        assertThatThrownBy(() -> committedEvidence(state(Map.of(), null,
            List.of(observation(List.of("not-a-uuid"))), 0)))
            .isInstanceOf(AgentContextPacketException.class);
    }

    @Test
    void correlationRequirementDistinguishesMissingOptionalAndRequiredToolCall() {
        assertThatThrownBy(() -> requireCorrelation(null, false))
            .isInstanceOf(AgentContextPacketException.class);

        AgentRuntimeCorrelationIds withoutTool = mock(AgentRuntimeCorrelationIds.class);
        when(withoutTool.toolCallId()).thenReturn(null);
        AgentRuntimeState withoutToolState = state(Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, withoutTool),
            null, List.of(), 0);
        assertThat(requireCorrelation(withoutToolState, false)).isSameAs(withoutTool);
        assertThatThrownBy(() -> requireCorrelation(withoutToolState, true))
            .isInstanceOf(AgentContextPacketException.class);

        AgentRuntimeCorrelationIds withTool = mock(AgentRuntimeCorrelationIds.class);
        when(withTool.toolCallId()).thenReturn(UUID.randomUUID());
        AgentRuntimeState withToolState = state(Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, withTool),
            null, List.of(), 0);
        assertThat(requireCorrelation(withToolState, true)).isSameAs(withTool);
    }

    @Test
    void capabilityScopeKeepsReadOnlyToolsAndRejectsScopeExpansion() {
        assertThat(allCapabilities(null)).isEmpty();
        assertThat(allCapabilities(state(Map.of(), null, List.of(), 0))).isEmpty();

        AgentCapabilityCatalog catalog = mock(AgentCapabilityCatalog.class);
        when(catalog.allCapabilityNames()).thenReturn(List.of("CALL_RAG", "SOURCE_READ", "WRITE"));
        AgentRuntimeState state = state(Map.of(), catalog, List.of(), 0);
        assertThat(allCapabilities(state)).containsExactly("CALL_RAG", "SOURCE_READ", "WRITE");
        assertThat(capabilityScope(state, null)).containsExactly("CALL_RAG", "SOURCE_READ");
        assertThat(capabilityScope(state, AgentRuntimeDecision.callAgent("WRITE", Map.of(), "why")))
            .containsExactly("CALL_RAG", "SOURCE_READ", "WRITE");
        assertThatThrownBy(() -> capabilityScope(state,
            AgentRuntimeDecision.callAgent("OUTSIDE", Map.of(), "why")))
            .isInstanceOf(AgentContextPacketException.class);
    }

    @Test
    void capabilityScopeAllowsExactBuiltInDeterministicCommandOnlyWhenRuntimeModeAllowsIt() {
        AgentCapabilityCatalog catalog = mock(AgentCapabilityCatalog.class);
        when(catalog.allCapabilityNames()).thenReturn(List.of("CALL_RAG", "SOURCE_READ"));
        AgentRuntimeModeSpec mode = mock(AgentRuntimeModeSpec.class);
        ModeDecisionPolicy decisions = mock(ModeDecisionPolicy.class);
        when(catalog.runtimeMode()).thenReturn(mode);
        when(mode.decisions()).thenReturn(decisions);
        AgentRuntimeState state = state(Map.of(), catalog, List.of(), 0);
        AgentRuntimeDecision deterministic = AgentRuntimeDecision.deterministicCommand(
                Map.of("intent", "DELETE"),
                "Удалить точный тест-кейс после подтверждения"
        );

        when(decisions.allows(AgentRuntimeDecisionType.DETERMINISTIC_COMMAND)).thenReturn(true);
        assertThat(capabilityScope(state, deterministic))
                .containsExactly("CALL_RAG", "SOURCE_READ", "DETERMINISTIC_COMMAND");

        when(decisions.allows(AgentRuntimeDecisionType.DETERMINISTIC_COMMAND)).thenReturn(false);
        assertThatThrownBy(() -> capabilityScope(state, deterministic))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION);
    }

    @Test
    void remainingBudgetCoversDefaultsClampsDeadlinesAndTokenPolicies() {
        AgentContextPacket.RemainingBudget defaults = remainingBudget(
            null, NOW.plusSeconds(1), AgentContextPacket.HARDENED_SCHEMA_VERSION
        );
        assertThat(defaults.maxSteps()).isEqualTo(3);
        assertThat(defaults.maxCapabilityCalls()).isEqualTo(3);
        assertThat(defaults.tokenLimitEnforced()).isFalse();

        AgentRuntimeBudget positive = new AgentRuntimeBudget(2, 2, 60, 100, 70);
        List<AgentRuntimeObservation> observations = List.of(observation(null), observation(null), observation(null));
        AgentRuntimeState overused = state(Map.of(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, positive),
            null, observations, 3);
        AgentContextPacket.RemainingBudget hardened = remainingBudget(
            overused, NOW.plus(Duration.ofDays(30)), AgentContextPacket.HARDENED_SCHEMA_VERSION
        );
        assertThat(hardened.maxSteps()).isZero();
        assertThat(hardened.maxCapabilityCalls()).isZero();
        assertThat(hardened.maxDurationMs()).isEqualTo(Integer.MAX_VALUE);
        assertThat(hardened.maxEstimatedTokens()).isEqualTo(30);
        assertThat(hardened.tokenLimitEnforced()).isTrue();

        AgentContextPacket.RemainingBudget legacy = remainingBudget(
            overused, NOW.minusSeconds(1), AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION
        );
        assertThat(legacy.maxDurationMs()).isZero();
        assertThat(legacy.maxEstimatedTokens()).isZero();
        assertThat(legacy.tokenLimitEnforced()).isFalse();

        AgentRuntimeBudget noTokenLimit = new AgentRuntimeBudget(2, 2, 60, 0, 0);
        assertThat(remainingBudget(state(Map.of(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, noTokenLimit),
            null, List.of(), 0), NOW.plusSeconds(2), AgentContextPacket.HARDENED_SCHEMA_VERSION)
            .tokenLimitEnforced()).isFalse();
    }

    @Test
    void aclScopeRejectsUntrustedIdentityAndPreservesAuthorizedSets() {
        assertThatThrownBy(() -> aclScope(state(Map.of(), null, List.of(), 0)))
            .isInstanceOf(AgentContextPacketException.class);
        assertThatThrownBy(() -> aclScope(state(identityPayload("user", "id", "UNKNOWN"),
            null, List.of(), 0))).isInstanceOf(AgentContextPacketException.class);
        assertThatThrownBy(() -> aclScope(state(identityPayload("user", "id", "CLIENT_ASSERTED"),
            null, List.of(), 0))).isInstanceOf(AgentContextPacketException.class);

        Map<String, Object> payload = authorizedIdentityPayload(false);
        AgentContextPacket.AclScope derived = aclScope(state(payload, null, List.of(), 0));
        assertThat(derived.basePermissions()).containsExactly("read");
        assertThat(derived.workflowGrantPermissions()).containsExactly("grant");
        assertThat(derived.permissions()).containsExactly("read", "grant");

        Map<String, Object> explicit = authorizedIdentityPayload(true);
        explicit.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
            isolation(List.of("role"), List.of("read"), List.of("project"), List.of("tenant")));
        assertThat(aclScope(state(explicit, null, List.of(), 0)).trustLevel()).isEqualTo("SERVER_INTERNAL");

        assertIsolationMismatch(explicit,
            isolation(List.of("other"), List.of("read"), List.of("project"), List.of("tenant")));
        assertIsolationMismatch(explicit,
            isolation(List.of("role"), List.of("other"), List.of("project"), List.of("tenant")));
        assertIsolationMismatch(explicit,
            isolation(List.of("role"), List.of("read"), List.of("other"), List.of("tenant")));
        assertIsolationMismatch(explicit,
            isolation(List.of("role"), List.of("read"), List.of("project"), List.of("other")));
    }

    private void assertIsolationMismatch(Map<String, Object> base, AgentRuntimeIsolationEnvelope isolation) {
        Map<String, Object> payload = new LinkedHashMap<>(base);
        payload.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, isolation);
        assertThatThrownBy(() -> aclScope(state(payload, null, List.of(), 0)))
            .isInstanceOf(AgentContextPacketException.class);
    }

    private Map<String, Object> identityPayload(String username, String userId, String trustLevel) {
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("username", username);
        identity.put("userId", userId);
        identity.put("trustLevel", trustLevel);
        return new LinkedHashMap<>(Map.of("requestIdentity", identity));
    }

    private Map<String, Object> authorizedIdentityPayload(boolean explicitBase) {
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("username", "user");
        identity.put("userId", "id");
        identity.put("trustLevel", RequestIdentity.TrustLevel.SERVER_INTERNAL.name());
        identity.put("roles", List.of("role", " ", "role"));
        identity.put("workflowGrantPermissions", List.of("grant"));
        identity.put("permissions", List.of("read", "grant"));
        if (explicitBase) {
            identity.put("basePermissions", List.of("read"));
        }
        identity.put("workflowAclGrantProvenance", List.of("approval"));
        identity.put("projectIds", List.of("project"));
        identity.put("tenantIds", List.of("tenant"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestIdentity", identity);
        payload.put("authorizedReadScopes", List.of("read-scope"));
        payload.put("authorizedWriteScopes", List.of("write-scope"));
        return payload;
    }

    private AgentRuntimeIsolationEnvelope isolation(
        List<String> roles,
        List<String> permissions,
        List<String> projects,
        List<String> tenants
    ) {
        return new AgentRuntimeIsolationEnvelope(
            UUID.randomUUID(), "user", "id", roles, permissions, "tenant", "project",
            tenants, projects, InteractionMode.AGENT, CapabilityProfile.AGENT, "test"
        );
    }

    private AgentRuntimeObservation observation(Object evidenceIds) {
        Map<String, Object> details = evidenceIds == null ? Map.of() : Map.of(
            AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS, evidenceIds
        );
        return new AgentRuntimeObservation("tool", AgentRuntimeObservation.Status.SUCCESS, "summary", details);
    }

    private SourceHandle sourceHandle() {
        return new SourceHandle(
            UUID.randomUUID(), UUID.randomUUID(), "source", List.of(), HASH, "text/plain", 1,
            SourceLifecycleStatus.READY, null, null, NOW, NOW
        );
    }

    private AgentRuntimeState state(
        Map<String, Object> payload,
        AgentCapabilityCatalog catalog,
        List<AgentRuntimeObservation> observations,
        int iteration
    ) {
        return new AgentRuntimeState(null, new AgentContext(payload), catalog, observations, iteration);
    }

    private List<SourceHandle> boundSources(AgentRuntimeState state) {
        return invoke("boundSources", types(AgentRuntimeState.class), state);
    }

    private List<UUID> committedEvidence(AgentRuntimeState state) {
        return invoke("committedEvidenceIds", types(AgentRuntimeState.class), state);
    }

    private AgentRuntimeCorrelationIds requireCorrelation(AgentRuntimeState state, boolean required) {
        return invoke("requireCorrelation", types(AgentRuntimeState.class, boolean.class), state, required);
    }

    private List<String> allCapabilities(AgentRuntimeState state) {
        return invoke("allCapabilities", types(AgentRuntimeState.class), state);
    }

    private List<String> capabilityScope(AgentRuntimeState state, AgentRuntimeDecision decision) {
        return invoke("capabilityScope", types(AgentRuntimeState.class, AgentRuntimeDecision.class), state, decision);
    }

    private AgentContextPacket.RemainingBudget remainingBudget(
        AgentRuntimeState state,
        Instant deadline,
        String schemaVersion
    ) {
        return invoke("remainingBudget", types(AgentRuntimeState.class, Instant.class, String.class),
            state, deadline, schemaVersion);
    }

    private AgentContextPacket.AclScope aclScope(AgentRuntimeState state) {
        return invoke("aclScope", types(AgentRuntimeState.class), state);
    }

    private Map<String, Object> payload(AgentRuntimeState state) {
        return invoke("payload", types(AgentRuntimeState.class), state);
    }

    private String firstText(String... values) {
        return invoke("firstText", types(String[].class), (Object) values);
    }

    private List<String> union(List<String> first, List<String> second) {
        return invoke("union", types(List.class, List.class), first, second);
    }

    private List<String> difference(List<String> first, List<String> second) {
        return invoke("difference", types(List.class, List.class), first, second);
    }

    private boolean sameSet(List<String> first, List<String> second) {
        return invoke("sameSet", types(List.class, List.class), first, second);
    }

    private static Class<?>[] types(Class<?>... values) {
        return values;
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = ContextPacketAssembler.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(assembler, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
