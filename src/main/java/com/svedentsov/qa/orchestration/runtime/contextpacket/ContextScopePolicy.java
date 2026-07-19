package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.orchestration.runtime.AgentDelegationPolicy;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Validates and projects authority only as a monotonic narrowing of the signed packet. */
final class ContextScopePolicy {

    private final ContextPacketCodec codec;

    ContextScopePolicy(ContextPacketCodec codec) {
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    void verifyInternal(AgentContextPacket packet) {
        if (packet.allowScopeExpansion()) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                    "ContextPacket requests scope expansion");
        }
        if (authorityBound(packet)) {
            AgentContextPacket.AclScope scope = packet.aclScope();
            if ((scope.username().isBlank() && scope.userId().isBlank())
                    || scope.trustLevel().isBlank()
                    || RequestIdentity.TrustLevel.CLIENT_ASSERTED.name().equals(scope.trustLevel())
                    || !sameSet(scope.permissions(), union(
                    scope.basePermissions(), scope.workflowGrantPermissions()))) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                        "Authority-bound ContextPacket has an invalid trusted subject or permission split");
            }
        }
        Set<String> sourceVersions = new LinkedHashSet<>();
        for (AgentContextPacket.SourceGrant source : packet.allowedSources()) {
            String key = source.sourceId() + ":" + source.versionId();
            if (!sourceVersions.add(key)) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                        "ContextPacket contains duplicate source grants");
            }
        }
        Set<UUID> evidenceIds = new LinkedHashSet<>();
        for (AgentContextPacket.EvidenceGrant evidence : packet.evidence()) {
            String safeExcerptHash = codec.sha256(evidence.excerpt());
            boolean safeExcerptBound = !AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(packet.schemaVersion())
                    || safeExcerptHash.equals(evidence.excerptHash());
            if (!evidenceIds.add(evidence.evidenceId())
                    || !packet.parentRunId().equals(evidence.runId())
                    || !safeExcerptBound
                    || packet.allowedSources().stream().noneMatch(source ->
                    source.sourceId().equals(evidence.sourceId())
                            && source.versionId().equals(evidence.versionId())
                            && source.contentHash().equals(evidence.contentHash()))) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                        "ContextPacket evidence exceeds signed source/run scope or has a wrong safe excerpt hash");
            }
        }
        if (!packet.remainingBudget().deadline().equals(packet.expiresAt())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH,
                    "ContextPacket deadline differs from signed expiry");
        }
    }

    void verifyContextScopes(Map<String, Object> payload, AgentContextPacket packet) {
        if (!isSubset(stringList(payload.get("authorizedReadScopes")), packet.aclScope().readScopes())
                || !isSubset(stringList(payload.get("authorizedWriteScopes")), packet.aclScope().writeScopes())
                || !isSubset(stringList(payload.get("authorizedProjectIds")), packet.aclScope().projectIds())
                || !isSubset(stringList(payload.get("authorizedTenantIds")), packet.aclScope().tenantIds())
                || !isSubset(stringList(payload.get(AgentDelegationPolicy.ALLOWED_TOOLSETS_KEY)),
                packet.toolsetScope())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                    "Child context attempts to expand ACL or capability scope");
        }
        if (authorityBound(packet)) {
            Map<String, Object> identity = map(payload.get("requestIdentity"));
            if (!sameSubject(packet.aclScope().username(), Objects.toString(identity.get("username"), ""))
                    || !sameSubject(packet.aclScope().userId(), Objects.toString(identity.get("userId"), ""))
                    || !Objects.equals(packet.aclScope().trustLevel(), Objects.toString(identity.get("trustLevel"), ""))
                    || !sameSet(stringList(identity.get("roles")), packet.aclScope().roles())
                    || !sameSet(stringList(identity.get("permissions")), packet.aclScope().permissions())
                    || !sameSet(stringList(identity.get("basePermissions")), packet.aclScope().basePermissions())
                    || !sameSet(stringList(identity.get("workflowGrantPermissions")),
                    packet.aclScope().workflowGrantPermissions())
                    || !sameSet(stringList(identity.get("workflowAclGrantProvenance")),
                    packet.aclScope().workflowGrantProvenance())) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                        "Child request identity differs from signed authority");
            }
        }
        Object rawIsolation = payload.get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        if (rawIsolation instanceof AgentRuntimeIsolationEnvelope isolation
                && (!packet.sessionId().equals(isolation.sessionId())
                || !isSubset(isolation.roles(), packet.aclScope().roles())
                || !isSubset(isolation.permissions(), packet.aclScope().permissions())
                || !isSubset(isolation.authorizedProjectIds(), packet.aclScope().projectIds())
                || !isSubset(isolation.authorizedTenantIds(), packet.aclScope().tenantIds()))) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                    "Child isolation envelope exceeds signed ACL scope");
        }
        for (SourceHandle handle : sourceHandles(payload.get(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES))) {
            if (packet.allowedSources().stream().noneMatch(source ->
                    source.sourceId().equals(handle.sourceId())
                            && source.versionId().equals(handle.versionId())
                            && source.contentHash().equals(handle.contentHash()))) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                        "Child context contains a source outside signed scope");
            }
        }
        if (packet.purpose() == AgentContextPacket.Purpose.DELEGATION
                && !packet.capabilityScope().contains(packet.delegatedTarget())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION,
                    "Delegated target is outside signed capability scope");
        }
    }

    void verifyCurrentAcl(AgentContextPacket packet, @Nullable RequestIdentity identity) {
        if (packet == null) {
            return;
        }
        if (requiresExactPrincipal(packet)) {
            AgentContextPacket.AclScope scope = packet.aclScope();
            if (identity == null
                    || !sameSubject(scope.username(), identity.username())
                    || !sameSubject(scope.userId(), identity.userId())
                    || !Objects.equals(scope.trustLevel(), identity.trustLevel().name())
                    || !sameSet(scope.roles(), identity.roles())
                    || !sameSet(scope.basePermissions(), identity.permissions())
                    || !sameSet(scope.projectIds(), identity.projectIds())
                    || !sameSet(scope.tenantIds(), identity.tenantIds())) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED,
                        "Current execution principal differs from signed principal");
            }
            return;
        }
        if (identity == null
                || !isSubset(packet.aclScope().roles(), identity.roles())
                || !isSubset(packet.aclScope().permissions(), identity.permissions())
                || !isSubset(packet.aclScope().projectIds(), identity.projectIds())
                || !isSubset(packet.aclScope().tenantIds(), identity.tenantIds())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED,
                    "Current authenticated ACL does not cover signed scope");
        }
    }

    void verifyCurrentAcl(
            AgentContextPacket packet,
            @Nullable RequestIdentity identity,
            @Nullable WorkflowAclGrant workflowGrant
    ) {
        verifyCurrentAcl(packet, identity);
        if (packet == null) {
            return;
        }
        WorkflowAclGrant grant = workflowGrant == null ? WorkflowAclGrant.empty() : workflowGrant;
        boolean valid = authorityBound(packet)
                ? sameSet(packet.aclScope().workflowGrantPermissions(), grant.permissions())
                && sameSet(packet.aclScope().workflowGrantProvenance(), grant.provenance())
                && sameSet(packet.aclScope().readScopes(), grant.readScopes())
                && sameSet(packet.aclScope().writeScopes(), grant.writeScopes())
                : isSubset(packet.aclScope().readScopes(), grant.readScopes())
                && isSubset(packet.aclScope().writeScopes(), grant.writeScopes());
        if (!valid) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED,
                    "Current workflow grant differs from signed authority");
        }
    }

    void revalidateCurrentAcl(AgentContextPacket packet, WorkflowAclGrantResolver resolver) {
        if (resolver == null) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED,
                    "Current ACL resolver is unavailable at the process boundary");
        }
        RequestIdentity identity = signedIdentity(packet);
        verifyCurrentAcl(packet, identity, resolver.resolve(identity));
    }

    RequestIdentity signedIdentity(AgentContextPacket packet) {
        AgentContextPacket.AclScope scope = Objects.requireNonNull(packet, "packet").aclScope();
        RequestIdentity.TrustLevel trust;
        try {
            trust = RequestIdentity.TrustLevel.valueOf(scope.trustLevel());
        } catch (IllegalArgumentException error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD,
                    "ContextPacket trust level is unsupported", error);
        }
        return new RequestIdentity(
                scope.username(),
                scope.userId(),
                scope.roles(),
                scope.basePermissions(),
                scope.projectIds(),
                scope.tenantIds(),
                trust
        );
    }

    Map<String, Object> attachToChildPayload(Map<String, Object> sourcePayload, AgentContextPacket packet) {
        Map<String, Object> payload = attachAuthority(sourcePayload, packet, true);
        payload.put(AgentDelegationPolicy.ALLOWED_TOOLSETS_KEY, packet.toolsetScope());
        Object rawIsolation = payload.get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        AgentRuntimeIsolationEnvelope parentIsolation = rawIsolation instanceof AgentRuntimeIsolationEnvelope value
                ? value : null;
        payload.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, isolation(packet, parentIsolation,
                "signed-context-packet"));
        return java.util.Collections.unmodifiableMap(payload);
    }

    Map<String, Object> attachToApprovalPayload(Map<String, Object> sourcePayload, AgentContextPacket packet) {
        return java.util.Collections.unmodifiableMap(attachAuthority(sourcePayload, packet, false));
    }

    AgentContext attachToRecoveryContext(AgentContext source, AgentContextPacket packet) {
        Map<String, Object> payload = attachAuthority(
                source == null ? Map.of() : source.payload(), packet, true);
        payload.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
                isolation(packet, null, "signed-recovery-context-packet"));
        return new AgentContext(packet.sessionId(), source == null ? "" : source.traceId(),
                java.util.Collections.unmodifiableMap(payload));
    }

    private Map<String, Object> attachAuthority(
            Map<String, Object> sourcePayload,
            AgentContextPacket packet,
            boolean removeInternalReferences
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(sourcePayload == null ? Map.of() : sourcePayload);
        if (removeInternalReferences) {
            payload.remove("knowledgeContext");
            payload.remove("filePath");
            payload.remove("storageUri");
            payload.remove("ownerId");
        }
        payload.put(AgentContextPacketService.CONTEXT_KEY, packet);
        payload.put(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES,
                packet.allowedSources().stream().map(AgentContextPacket.SourceGrant::toSourceHandle).toList());
        payload.put("authorizedReadScopes", packet.aclScope().readScopes());
        payload.put("authorizedWriteScopes", packet.aclScope().writeScopes());
        payload.put("authorizedProjectIds", packet.aclScope().projectIds());
        payload.put("authorizedTenantIds", packet.aclScope().tenantIds());
        payload.put("requestIdentity", identityMap(packet));
        return payload;
    }

    private Map<String, Object> identityMap(AgentContextPacket packet) {
        Map<String, Object> identity = new LinkedHashMap<>();
        putIfPresent(identity, "username", packet.aclScope().username());
        putIfPresent(identity, "userId", packet.aclScope().userId());
        putIfPresent(identity, "trustLevel", packet.aclScope().trustLevel());
        identity.put("roles", packet.aclScope().roles());
        identity.put("permissions", packet.aclScope().permissions());
        identity.put("basePermissions", packet.aclScope().basePermissions());
        identity.put("workflowGrantPermissions", packet.aclScope().workflowGrantPermissions());
        identity.put("workflowAclGrantProvenance", packet.aclScope().workflowGrantProvenance());
        identity.put("projectIds", packet.aclScope().projectIds());
        identity.put("tenantIds", packet.aclScope().tenantIds());
        return Map.copyOf(identity);
    }

    private AgentRuntimeIsolationEnvelope isolation(
            AgentContextPacket packet,
            @Nullable AgentRuntimeIsolationEnvelope parent,
            String provenance
    ) {
        return new AgentRuntimeIsolationEnvelope(
                packet.sessionId(),
                emptyToNull(packet.aclScope().username()),
                emptyToNull(packet.aclScope().userId()),
                packet.aclScope().roles(),
                packet.aclScope().permissions(),
                firstOrNull(packet.aclScope().tenantIds()),
                firstOrNull(packet.aclScope().projectIds()),
                packet.aclScope().tenantIds(),
                packet.aclScope().projectIds(),
                parent == null ? null : parent.mode(),
                CapabilityProfile.AGENT,
                provenance,
                parent == null ? "" : parent.runtimeModeId(),
                parent == null ? "" : parent.runtimeModeFingerprint(),
                parent == null ? "" : parent.runtimeModeSelectedBy()
        );
    }

    private List<SourceHandle> sourceHandles(Object raw) {
        if (!(raw instanceof Collection<?> values)) {
            return List.of();
        }
        List<SourceHandle> handles = new ArrayList<>();
        for (Object value : values) {
            handles.add(value instanceof SourceHandle source
                    ? source
                    : codec.convert(value, SourceHandle.class));
        }
        return List.copyOf(handles);
    }

    private Map<String, Object> map(Object raw) {
        if (!(raw instanceof Map<?, ?> values)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private List<String> stringList(Object raw) {
        if (!(raw instanceof Collection<?> values)) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).map(String::valueOf)
                .map(String::trim).filter(value -> !value.isEmpty()).distinct().toList();
    }

    private boolean authorityBound(AgentContextPacket packet) {
        return AgentContextPacket.AUTHORITY_BOUND_SCHEMA_VERSION.equals(packet.schemaVersion())
                || AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(packet.schemaVersion());
    }

    private boolean requiresExactPrincipal(AgentContextPacket packet) {
        return authorityBound(packet) || packet.purpose() == AgentContextPacket.Purpose.APPROVAL_RESUME;
    }

    private boolean isSubset(List<String> requested, List<String> allowed) {
        return new LinkedHashSet<>(allowed == null ? List.of() : allowed)
                .containsAll(requested == null ? List.of() : requested);
    }

    private boolean sameSet(List<String> first, List<String> second) {
        return new LinkedHashSet<>(first == null ? List.of() : first)
                .equals(new LinkedHashSet<>(second == null ? List.of() : second));
    }

    private boolean sameSubject(String signed, String current) {
        String left = signed == null ? "" : signed.trim();
        String right = current == null ? "" : current.trim();
        return left.equals(right);
    }

    private List<String> union(List<String> first, List<String> second) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (first != null) {
            values.addAll(first);
        }
        if (second != null) {
            values.addAll(second);
        }
        return List.copyOf(values);
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null && !String.valueOf(value).isBlank()) {
            target.put(key, value);
        }
    }

    private String firstOrNull(List<String> values) {
        return values == null || values.isEmpty() ? null : values.getFirst();
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private AgentContextPacketException failure(AgentContextPacketFailureCode code, String message) {
        return new AgentContextPacketException(code, message);
    }

    private AgentContextPacketException failure(
            AgentContextPacketFailureCode code,
            String message,
            Throwable cause
    ) {
        return new AgentContextPacketException(code, message, cause);
    }
}
