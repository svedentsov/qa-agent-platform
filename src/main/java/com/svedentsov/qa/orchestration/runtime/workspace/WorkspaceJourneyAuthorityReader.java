package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.VerifiedContext;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantHashing;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Resolves J8 authority from its append-only run binding, never from generic task input. */
@Component
final class WorkspaceJourneyAuthorityReader {

    private static final TypeReference<List<VerifiedContext>> CONTEXT_LIST =
            new TypeReference<>() { };

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    WorkspaceJourneyAuthorityReader(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    Mono<Command> attach(Command command) {
        Command envelope = Objects.requireNonNull(command, "command");
        return databaseClient.sql("""
                SELECT binding.workspace_id, binding.tenant_id, binding.project_id,
                       binding.session_id, binding.scope_hash, binding.plan_hash,
                       binding.binding_hash, binding.verified_context_json,
                       binding.verified_context_hash
                FROM agent_qa_assistant_run_bindings binding
                WHERE binding.workspace_run_id = :runId
                """)
                .bind("runId", envelope.runId())
                .map((row, metadata) -> new StoredAuthority(
                        row.get("workspace_id", UUID.class),
                        row.get("tenant_id", String.class),
                        row.get("project_id", UUID.class),
                        row.get("session_id", UUID.class),
                        row.get("scope_hash", String.class),
                        row.get("plan_hash", String.class),
                        row.get("binding_hash", String.class),
                        row.get("verified_context_json", String.class),
                        row.get("verified_context_hash", String.class)))
                .one()
                .map(stored -> bind(envelope, stored))
                .switchIfEmpty(Mono.defer(() -> envelope.authority().isEmpty()
                        ? Mono.just(envelope)
                        : Mono.error(rejected("WORKSPACE_JOURNEY_AUTHORITY_BINDING_MISSING"))));
    }

    private Command bind(Command command, StoredAuthority stored) {
        if (stored.workspaceId() == null || stored.tenantId() == null
                || stored.projectId() == null || stored.sessionId() == null
                || stored.scopeHash() == null || stored.planHash() == null
                || stored.bindingHash() == null || stored.contextJson() == null
                || stored.contextHash() == null
                || !stored.workspaceId().equals(command.workspaceId())
                || !stored.tenantId().equals(command.scope().tenantId())
                || !stored.projectId().equals(command.scope().projectId())
                || !stored.sessionId().equals(command.scope().sessionId())) {
            throw rejected("WORKSPACE_JOURNEY_AUTHORITY_SCOPE_INVALID");
        }
        AssistantScope scope = new AssistantScope(
                stored.tenantId(), stored.projectId(), stored.sessionId(), stored.workspaceId());
        if (!scope.scopeHash().equals(stored.scopeHash())) {
            throw rejected("WORKSPACE_JOURNEY_AUTHORITY_SCOPE_HASH_INVALID");
        }
        List<VerifiedContext> contexts = contexts(stored.contextJson());
        if (!QaAssistantHashing.verifiedContextHash(contexts).equals(stored.contextHash())
                || contexts.stream().anyMatch(context ->
                        context.evidence().integrity() != EvidenceIntegrity.VERIFIED
                                || context.evidence().kind() != EvidenceKind.CONTEXT
                                || !context.evidence().scopeHash().equals(stored.scopeHash())
                                || !context.evidence().contentHash().equals(
                                context.artifactHash()))) {
            throw rejected("WORKSPACE_JOURNEY_AUTHORITY_CONTEXT_HASH_INVALID");
        }
        Authority expected = new Authority(
                stored.scopeHash(), stored.planHash(), stored.bindingHash(),
                contexts.stream().map(this::reference).toList());
        if (command.authority().isEmpty() || !command.authority().orElseThrow().equals(expected)) {
            throw rejected("WORKSPACE_JOURNEY_AUTHORITY_ENVELOPE_MISMATCH");
        }
        return new Command(
                command.workspaceId(), command.runId(), command.stepId(), command.stepKey(),
                command.binding(), command.scope(), java.util.Optional.of(expected),
                command.parentArtifacts(), command.inputHash(), command.input(),
                command.expectedArtifacts(), command.requiredChecks());
    }

    private List<VerifiedContext> contexts(String json) {
        try {
            return List.copyOf(objectMapper.readValue(json, CONTEXT_LIST));
        } catch (Exception error) {
            SecurityException rejected = rejected(
                    "WORKSPACE_JOURNEY_AUTHORITY_CONTEXT_ENCODING_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private ContextReference reference(VerifiedContext context) {
        try {
            UUID artifactId = UUID.fromString(context.artifactRef());
            return new ContextReference(
                    context.kind().name(), context.artifactRef(), artifactId,
                    context.artifactType(), context.schemaVersion(), context.artifactHash(),
                    context.evidence().evidenceId(), context.evidence().source(),
                    context.evidence().observedAt());
        } catch (IllegalArgumentException error) {
            SecurityException rejected = rejected(
                    "WORKSPACE_JOURNEY_AUTHORITY_CONTEXT_REFERENCE_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private SecurityException rejected(String code) {
        return new SecurityException(code);
    }

    private record StoredAuthority(
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String scopeHash,
            String planHash,
            String bindingHash,
            String contextJson,
            String contextHash
    ) {
    }
}
