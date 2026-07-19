package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentDelegationPolicy;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ContextScopePolicyVerificationBoundaryTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String HASH = "a".repeat(64);
    private final ContextPacketCodec codec = new ContextPacketCodec(null);
    private final ContextScopePolicy policy = new ContextScopePolicy(codec);
    private UUID sessionId;
    private UUID runId;

    @BeforeEach
    void setUp() {
        sessionId = UUID.randomUUID();
        runId = UUID.randomUUID();
    }

    @Test
    void internalVerificationRejectsEachAuthoritySourceEvidenceAndDeadlineMutation() {
        AgentContextPacket valid = packet(AgentContextPacket.HARDENED_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        SourceHandle handle = source();
        AgentContextPacket.SourceGrant source = AgentContextPacket.SourceGrant.from(handle);
        AgentContextPacket.EvidenceGrant evidence = evidence(UUID.randomUUID(), runId, source, "safe");
        when(valid.allowedSources()).thenReturn(List.of(source));
        when(valid.evidence()).thenReturn(List.of(evidence));
        assertThatCode(() -> policy.verifyInternal(valid)).doesNotThrowAnyException();

        AgentContextPacket expansion = packet(AgentContextPacket.CURRENT_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        when(expansion.allowScopeExpansion()).thenReturn(true);
        rejected(() -> policy.verifyInternal(expansion));

        for (AgentContextPacket.AclScope invalid : List.of(
            acl("", "", "SERVER_INTERNAL", List.of("base", "grant"), List.of("base"), List.of("grant")),
            acl("user", "", "", List.of("base", "grant"), List.of("base"), List.of("grant")),
            acl("user", "", "CLIENT_ASSERTED", List.of("base", "grant"), List.of("base"), List.of("grant")),
            acl("user", "", "SERVER_INTERNAL", List.of("other"), List.of("base"), List.of("grant"))
        )) {
            rejected(() -> policy.verifyInternal(packet(
                AgentContextPacket.HARDENED_SCHEMA_VERSION, AgentContextPacket.Purpose.DELEGATION, invalid)));
        }

        AgentContextPacket duplicateSources = packet(AgentContextPacket.CURRENT_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        when(duplicateSources.allowedSources()).thenReturn(List.of(source, source));
        rejected(() -> policy.verifyInternal(duplicateSources));

        AgentContextPacket duplicateEvidence = packet(AgentContextPacket.CURRENT_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        when(duplicateEvidence.allowedSources()).thenReturn(List.of(source));
        when(duplicateEvidence.evidence()).thenReturn(List.of(evidence, evidence));
        rejected(() -> policy.verifyInternal(duplicateEvidence));

        AgentContextPacket wrongRun = packet(AgentContextPacket.CURRENT_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        when(wrongRun.allowedSources()).thenReturn(List.of(source));
        when(wrongRun.evidence()).thenReturn(List.of(evidence(UUID.randomUUID(), UUID.randomUUID(), source, "safe")));
        rejected(() -> policy.verifyInternal(wrongRun));

        AgentContextPacket wrongExcerpt = packet(AgentContextPacket.HARDENED_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        when(wrongExcerpt.allowedSources()).thenReturn(List.of(source));
        AgentContextPacket.EvidenceGrant forgedExcerpt = new AgentContextPacket.EvidenceGrant(
            UUID.randomUUID(), runId, UUID.randomUUID(), source.sourceId(), source.versionId(), "chunk", HASH,
            "changed", HASH, "RAG", 1.0
        );
        when(wrongExcerpt.evidence()).thenReturn(List.of(forgedExcerpt));
        rejected(() -> policy.verifyInternal(wrongExcerpt));

        AgentContextPacket outsideSource = packet(AgentContextPacket.CURRENT_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        when(outsideSource.allowedSources()).thenReturn(List.of(source));
        AgentContextPacket.SourceGrant otherSource = AgentContextPacket.SourceGrant.from(source());
        when(outsideSource.evidence()).thenReturn(List.of(evidence(UUID.randomUUID(), runId, otherSource, "safe")));
        rejected(() -> policy.verifyInternal(outsideSource));

        AgentContextPacket wrongDeadline = packet(AgentContextPacket.CURRENT_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        when(wrongDeadline.remainingBudget()).thenReturn(
            new AgentContextPacket.RemainingBudget(1, 1, 1, 0, false, NOW.plusSeconds(120)));
        rejected(() -> policy.verifyInternal(wrongDeadline));
    }

    @Test
    void contextVerificationRejectsEveryAclIdentityIsolationSourceAndCapabilityExpansion() {
        AgentContextPacket packet = packet(AgentContextPacket.HARDENED_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        Map<String, Object> valid = payload();
        assertThatCode(() -> policy.verifyContextScopes(valid, packet)).doesNotThrowAnyException();

        for (String key : List.of(
            "authorizedReadScopes", "authorizedWriteScopes", "authorizedProjectIds", "authorizedTenantIds",
            AgentDelegationPolicy.ALLOWED_TOOLSETS_KEY
        )) {
            Map<String, Object> changed = copyPayload(valid);
            changed.put(key, List.of("outside"));
            rejected(() -> policy.verifyContextScopes(changed, packet));
        }

        for (String key : List.of(
            "username", "userId", "trustLevel", "roles", "permissions", "basePermissions",
            "workflowGrantPermissions", "workflowAclGrantProvenance"
        )) {
            Map<String, Object> changed = copyPayload(valid);
            Map<String, Object> identity = new LinkedHashMap<>(castMap(changed.get("requestIdentity")));
            identity.put(key, key.endsWith("name") || key.equals("userId") || key.equals("trustLevel")
                ? "outside" : List.of("outside"));
            changed.put("requestIdentity", identity);
            rejected(() -> policy.verifyContextScopes(changed, packet));
        }

        AgentRuntimeIsolationEnvelope matching = isolation(sessionId, List.of("role"), List.of("base"),
            List.of("project"), List.of("tenant"));
        Map<String, Object> withIsolation = copyPayload(valid);
        withIsolation.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, matching);
        assertThatCode(() -> policy.verifyContextScopes(withIsolation, packet)).doesNotThrowAnyException();
        for (AgentRuntimeIsolationEnvelope invalid : List.of(
            isolation(UUID.randomUUID(), List.of("role"), List.of("base"), List.of("project"), List.of("tenant")),
            isolation(sessionId, List.of("outside"), List.of("base"), List.of("project"), List.of("tenant")),
            isolation(sessionId, List.of("role"), List.of("outside"), List.of("project"), List.of("tenant")),
            isolation(sessionId, List.of("role"), List.of("base"), List.of("outside"), List.of("tenant")),
            isolation(sessionId, List.of("role"), List.of("base"), List.of("project"), List.of("outside"))
        )) {
            Map<String, Object> changed = copyPayload(valid);
            changed.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, invalid);
            rejected(() -> policy.verifyContextScopes(changed, packet));
        }

        SourceHandle allowed = source();
        when(packet.allowedSources()).thenReturn(List.of(AgentContextPacket.SourceGrant.from(allowed)));
        Map<String, Object> withSource = copyPayload(valid);
        withSource.put(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES, List.of(allowed));
        assertThatCode(() -> policy.verifyContextScopes(withSource, packet)).doesNotThrowAnyException();
        withSource.put(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES, List.of(source()));
        rejected(() -> policy.verifyContextScopes(withSource, packet));

        when(packet.capabilityScope()).thenReturn(List.of("SOURCE_READ"));
        rejected(() -> policy.verifyContextScopes(valid, packet));

        AgentContextPacket approval = packet(AgentContextPacket.HARDENED_SCHEMA_VERSION,
            AgentContextPacket.Purpose.APPROVAL_RESUME, acl());
        when(approval.capabilityScope()).thenReturn(List.of());
        assertThatCode(() -> policy.verifyContextScopes(valid, approval)).doesNotThrowAnyException();
    }

    @Test
    void currentAclVerificationCoversExactLegacyAndWorkflowGrantBranches() {
        AgentContextPacket exact = packet(AgentContextPacket.HARDENED_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        RequestIdentity identity = identity("user", "id", List.of("role"), List.of("base"),
            List.of("project"), List.of("tenant"), RequestIdentity.TrustLevel.SERVER_INTERNAL);
        assertThatCode(() -> policy.verifyCurrentAcl(exact, identity)).doesNotThrowAnyException();
        policy.verifyCurrentAcl(null, null);
        rejected(() -> policy.verifyCurrentAcl(exact, null));

        for (RequestIdentity invalid : List.of(
            identity("other", "id", List.of("role"), List.of("base"), List.of("project"), List.of("tenant"),
                RequestIdentity.TrustLevel.SERVER_INTERNAL),
            identity("user", "other", List.of("role"), List.of("base"), List.of("project"), List.of("tenant"),
                RequestIdentity.TrustLevel.SERVER_INTERNAL),
            identity("user", "id", List.of("role"), List.of("base"), List.of("project"), List.of("tenant"),
                RequestIdentity.TrustLevel.AUTHENTICATED),
            identity("user", "id", List.of("outside"), List.of("base"), List.of("project"), List.of("tenant"),
                RequestIdentity.TrustLevel.SERVER_INTERNAL),
            identity("user", "id", List.of("role"), List.of("outside"), List.of("project"), List.of("tenant"),
                RequestIdentity.TrustLevel.SERVER_INTERNAL),
            identity("user", "id", List.of("role"), List.of("base"), List.of("outside"), List.of("tenant"),
                RequestIdentity.TrustLevel.SERVER_INTERNAL),
            identity("user", "id", List.of("role"), List.of("base"), List.of("project"), List.of("outside"),
                RequestIdentity.TrustLevel.SERVER_INTERNAL)
        )) {
            rejected(() -> policy.verifyCurrentAcl(exact, invalid));
        }

        AgentContextPacket legacy = packet(AgentContextPacket.CURRENT_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        RequestIdentity superset = identity("any", "any", List.of("role", "extra"),
            List.of("base", "grant", "extra"), List.of("project", "extra"), List.of("tenant", "extra"),
            RequestIdentity.TrustLevel.AUTHENTICATED);
        assertThatCode(() -> policy.verifyCurrentAcl(legacy, superset)).doesNotThrowAnyException();
        rejected(() -> policy.verifyCurrentAcl(legacy, null));
        rejected(() -> policy.verifyCurrentAcl(legacy, identity("u", "i", List.of(), List.of(), List.of(), List.of(),
            RequestIdentity.TrustLevel.AUTHENTICATED)));

        WorkflowAclGrant exactGrant = new WorkflowAclGrant(
            List.of("grant"), List.of("read"), List.of("write"), List.of("approval"));
        assertThatCode(() -> policy.verifyCurrentAcl(exact, identity, exactGrant)).doesNotThrowAnyException();
        rejected(() -> policy.verifyCurrentAcl(exact, identity, null));
        assertThatCode(() -> policy.verifyCurrentAcl(legacy, superset, new WorkflowAclGrant(
            List.of(), List.of("read", "extra"), List.of("write", "extra"), List.of())))
            .doesNotThrowAnyException();
        rejected(() -> policy.verifyCurrentAcl(legacy, superset,
            new WorkflowAclGrant(List.of(), List.of(), List.of(), List.of())));
        policy.verifyCurrentAcl(null, null, null);
    }

    @Test
    void signedIdentityRevalidationAndPayloadAttachmentCoverBothAuthorityModes() {
        AgentContextPacket packet = packet(AgentContextPacket.HARDENED_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION, acl());
        RequestIdentity signed = policy.signedIdentity(packet);
        assertThat(signed.username()).isEqualTo("user");
        assertThat(signed.permissions()).containsExactly("base");

        AgentContextPacket invalidTrust = packet(AgentContextPacket.HARDENED_SCHEMA_VERSION,
            AgentContextPacket.Purpose.DELEGATION,
            acl("user", "id", "BAD", List.of("base", "grant"), List.of("base"), List.of("grant")));
        rejected(() -> policy.signedIdentity(invalidTrust));
        rejected(() -> policy.revalidateCurrentAcl(packet, null));

        WorkflowAclGrantResolver resolver = mock(WorkflowAclGrantResolver.class);
        when(resolver.resolve(org.mockito.ArgumentMatchers.any())).thenReturn(new WorkflowAclGrant(
            List.of("grant"), List.of("read"), List.of("write"), List.of("approval")));
        assertThatCode(() -> policy.revalidateCurrentAcl(packet, resolver)).doesNotThrowAnyException();

        Map<String, Object> source = new LinkedHashMap<>();
        source.put("knowledgeContext", "secret");
        source.put("filePath", "path");
        source.put("storageUri", "uri");
        source.put("ownerId", "owner");
        source.put("keep", "value");
        source.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
            isolation(sessionId, List.of("role"), List.of("base"), List.of("project"), List.of("tenant")));

        Map<String, Object> child = policy.attachToChildPayload(source, packet);
        assertThat(child).containsEntry("keep", "value").doesNotContainKeys(
            "knowledgeContext", "filePath", "storageUri", "ownerId");
        assertThat(child.get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY))
            .isInstanceOf(AgentRuntimeIsolationEnvelope.class);

        Map<String, Object> approval = policy.attachToApprovalPayload(source, packet);
        assertThat(approval).containsKeys("knowledgeContext", "filePath", "storageUri", "ownerId");
        AgentContext recoveredFromNull = policy.attachToRecoveryContext(null, packet);
        assertThat(recoveredFromNull.traceId()).isEmpty();
        AgentContext recovered = policy.attachToRecoveryContext(new AgentContext(sessionId, "trace", source), packet);
        assertThat(recovered.traceId()).isEqualTo("trace");
    }

    private void rejected(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(AgentContextPacketException.class);
    }

    private AgentContextPacket packet(
        String schema,
        AgentContextPacket.Purpose purpose,
        AgentContextPacket.AclScope scope
    ) {
        AgentContextPacket packet = mock(AgentContextPacket.class);
        when(packet.schemaVersion()).thenReturn(schema);
        when(packet.purpose()).thenReturn(purpose);
        when(packet.aclScope()).thenReturn(scope);
        when(packet.sessionId()).thenReturn(sessionId);
        when(packet.parentRunId()).thenReturn(runId);
        when(packet.expiresAt()).thenReturn(NOW.plusSeconds(60));
        when(packet.remainingBudget()).thenReturn(
            new AgentContextPacket.RemainingBudget(1, 1, 60_000, 0, false, NOW.plusSeconds(60)));
        when(packet.allowedSources()).thenReturn(List.of());
        when(packet.evidence()).thenReturn(List.of());
        when(packet.capabilityScope()).thenReturn(List.of("CALL_RAG"));
        when(packet.toolsetScope()).thenReturn(List.of("read-only"));
        when(packet.delegatedTarget()).thenReturn("CALL_RAG");
        when(packet.allowScopeExpansion()).thenReturn(false);
        return packet;
    }

    private AgentContextPacket.AclScope acl() {
        return acl("user", "id", "SERVER_INTERNAL", List.of("base", "grant"),
            List.of("base"), List.of("grant"));
    }

    private AgentContextPacket.AclScope acl(
        String username,
        String userId,
        String trust,
        List<String> permissions,
        List<String> base,
        List<String> workflow
    ) {
        return new AgentContextPacket.AclScope(
            username, userId, trust, List.of("role"), permissions, base, workflow, List.of("approval"),
            List.of("read"), List.of("write"), List.of("project"), List.of("tenant")
        );
    }

    private Map<String, Object> payload() {
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("username", "user");
        identity.put("userId", "id");
        identity.put("trustLevel", "SERVER_INTERNAL");
        identity.put("roles", List.of("role"));
        identity.put("permissions", List.of("base", "grant"));
        identity.put("basePermissions", List.of("base"));
        identity.put("workflowGrantPermissions", List.of("grant"));
        identity.put("workflowAclGrantProvenance", List.of("approval"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestIdentity", identity);
        payload.put("authorizedReadScopes", List.of("read"));
        payload.put("authorizedWriteScopes", List.of("write"));
        payload.put("authorizedProjectIds", List.of("project"));
        payload.put("authorizedTenantIds", List.of("tenant"));
        payload.put(AgentDelegationPolicy.ALLOWED_TOOLSETS_KEY, List.of("read-only"));
        return payload;
    }

    private Map<String, Object> copyPayload(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>(source);
        copy.put("requestIdentity", new LinkedHashMap<>(castMap(source.get("requestIdentity"))));
        return copy;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }

    private RequestIdentity identity(
        String username,
        String userId,
        List<String> roles,
        List<String> permissions,
        List<String> projects,
        List<String> tenants,
        RequestIdentity.TrustLevel trust
    ) {
        return new RequestIdentity(username, userId, roles, permissions, projects, tenants, trust);
    }

    private AgentRuntimeIsolationEnvelope isolation(
        UUID session,
        List<String> roles,
        List<String> permissions,
        List<String> projects,
        List<String> tenants
    ) {
        return new AgentRuntimeIsolationEnvelope(
            session, "user", "id", roles, permissions, "tenant", "project", tenants, projects,
            InteractionMode.AGENT, CapabilityProfile.AGENT, "test", "mode", HASH, "test"
        );
    }

    private SourceHandle source() {
        return new SourceHandle(
            UUID.randomUUID(), UUID.randomUUID(), "source", List.of(), HASH, "text/plain", 1,
            SourceLifecycleStatus.READY, null, null, NOW, NOW
        );
    }

    private AgentContextPacket.EvidenceGrant evidence(
        UUID evidenceId,
        UUID evidenceRunId,
        AgentContextPacket.SourceGrant source,
        String excerpt
    ) {
        return new AgentContextPacket.EvidenceGrant(
            evidenceId, evidenceRunId, UUID.randomUUID(), source.sourceId(), source.versionId(), "chunk",
            source.contentHash(), excerpt, codec.sha256(excerpt), "RAG", 1.0
        );
    }
}
