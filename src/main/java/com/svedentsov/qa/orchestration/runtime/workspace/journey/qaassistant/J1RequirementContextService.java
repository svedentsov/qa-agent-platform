package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextApiDtos.ApprovedSource;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextApiDtos.CreateRequest;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextApiDtos.ManualSource;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;

/** Подготавливает единственный проверенный REQUIREMENT_SNAPSHOT без доверия внутренним полям запроса. */
@Service
public final class J1RequirementContextService {

    private final J1RequirementContextRepository repository;
    private final J1RequirementContextCodec codec;
    private final SecurityContextAccessor securityContext;
    private final OrchestrationIdSource ids;

    public J1RequirementContextService(
            J1RequirementContextRepository repository,
            J1RequirementContextCodec codec,
            SecurityContextAccessor securityContext,
            OrchestrationIdSource ids
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.ids = Objects.requireNonNull(ids, "ids");
    }

    public Flux<ApprovedRequirementOption> approvedRequirements(AssistantScope scope) {
        return repository.approvedRequirements(Objects.requireNonNull(scope, "scope"));
    }

    public Mono<CaptureView> create(AssistantScope scope, CreateRequest request) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        CreateRequest value = Objects.requireNonNull(request, "request");
        return trustedActor().flatMap(actor -> switch (value.source()) {
            case ApprovedSource selected -> repository
                    .approvedRequirement(exactScope, selected.requirementId())
                    .switchIfEmpty(Mono.error(new IllegalArgumentException(
                            "J1_APPROVED_REQUIREMENT_NOT_AVAILABLE")))
                    .flatMap(option -> option.canUse()
                            ? create(exactScope, value, actor,
                            SourceKind.APPROVED_REQUIREMENT, option.requirementId(),
                            selectedRequirement(option))
                            : Mono.error(new IllegalArgumentException(
                            "J1_APPROVED_REQUIREMENT_NOT_READY:" + option.unavailableReason())));
            case ManualSource manual -> create(exactScope, value, actor,
                    SourceKind.MANUAL_INPUT, null,
                    manualRequirement(exactScope, actor, value.idempotencyKey(), manual.draft()));
        });
    }

    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        return repository.find(
                Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"));
    }

    private Mono<CaptureView> create(
            AssistantScope scope,
            CreateRequest request,
            String actor,
            SourceKind sourceKind,
            UUID sourceRequirementId,
            Requirement requirement
    ) {
        J1RequirementContextCodec.CanonicalRequirement canonical = codec.encode(requirement);
        return repository.create(new CreateCommand(
                ids.next("j1-requirement-context-capture"),
                ids.next("j1-requirement-context-run"),
                ids.next("j1-requirement-context-step"),
                ids.next("j1-requirement-context-task"),
                ids.next("j1-requirement-context-artifact"),
                ids.next("j1-requirement-context-receipt"),
                ids.next("j1-requirement-context-evidence"),
                scope, sourceKind, sourceRequirementId, canonical.requirement(),
                canonical.payloadJson(), canonical.payloadHash(), actor,
                request.idempotencyKey()));
    }

    private Requirement selectedRequirement(ApprovedRequirementOption option) {
        return new Requirement(
                option.requirementId(), option.title(), option.statement(),
                option.acceptanceCriteria(), option.businessRules(),
                option.openQuestions(), option.sourceReferences());
    }

    private Requirement manualRequirement(
            AssistantScope scope,
            String actor,
            String idempotencyKey,
            ManualRequirementDraft draft
    ) {
        UUID requirementId = deterministicRequirementId(scope, actor, idempotencyKey, draft);
        List<AcceptanceCriterion> criteria = new ArrayList<>();
        for (int index = 0; index < draft.acceptanceCriteria().size(); index++) {
            ManualCriterion criterion = draft.acceptanceCriteria().get(index);
            criteria.add(new AcceptanceCriterion(
                    "AC-%03d".formatted(index + 1),
                    criterion.statement(), criterion.verifiable()));
        }
        return new Requirement(
                requirementId, draft.title(), draft.statement(), criteria,
                draft.businessRules(), draft.openQuestions(), draft.sourceReferences());
    }

    private UUID deterministicRequirementId(
            AssistantScope scope,
            String actor,
            String idempotencyKey,
            ManualRequirementDraft draft
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            add(digest, "j1-manual-requirement-v1");
            add(digest, scope.tenantId());
            add(digest, scope.projectId().toString());
            add(digest, scope.sessionId().toString());
            add(digest, scope.workspaceId().toString());
            add(digest, actor);
            add(digest, idempotencyKey);
            add(digest, draft.title());
            add(digest, draft.statement());
            draft.acceptanceCriteria().forEach(criterion -> {
                add(digest, criterion.statement());
                add(digest, Boolean.toString(criterion.verifiable()));
            });
            draft.businessRules().forEach(value -> add(digest, value));
            draft.openQuestions().forEach(value -> add(digest, value));
            draft.sourceReferences().forEach(value -> add(digest, value));
            byte[] bytes = digest.digest();
            bytes[6] = (byte) ((bytes[6] & 0x0f) | 0x50);
            bytes[8] = (byte) ((bytes[8] & 0x3f) | 0x80);
            ByteBuffer buffer = ByteBuffer.wrap(bytes, 0, 16);
            return new UUID(buffer.getLong(), buffer.getLong());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private void add(MessageDigest digest, String value) {
        byte[] bytes = Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private Mono<String> trustedActor() {
        return securityContext.getCurrentTrustedIdentity()
                .flatMap(identity -> {
                    String actor = identity.userId() != null && !identity.userId().isBlank()
                            ? identity.userId() : identity.username();
                    if (actor == null || actor.isBlank() || actor.strip().length() > 160) {
                        return Mono.empty();
                    }
                    return Mono.just(actor.strip());
                })
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "J1_REQUIREMENT_TRUSTED_ACTOR_REQUIRED")));
    }
}
