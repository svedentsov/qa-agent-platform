package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.identity.PushActorPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorCloneContracts.CloneSource;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorCloneContracts.CloneSourceResponse;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROMPT_EDIT;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.evaluatorCode;

@Service
public class PushGlobalEvaluatorCloneService {
    private final PushGlobalEvaluatorService catalog;
    private final PushEvaluatorCatalogService reader;
    private final PushGlobalEvaluatorClonePort clones;
    private final PushPermissionPort permissions;
    private final PushActorPort actors;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PushGlobalEvaluatorCloneService(PushGlobalEvaluatorService catalog, PushEvaluatorCatalogService reader,
                                           PushGlobalEvaluatorClonePort clones, PushPermissionPort permissions,
                                           PushActorPort actors, ObjectMapper mapper, Clock clock) {
        this.catalog = catalog;
        this.reader = reader;
        this.clones = clones;
        this.permissions = permissions;
        this.actors = actors;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public Mono<CloneSource> cloneVersion(String sourceCode, UUID sourceVersionId, String targetCode,
                                          String label, String description, String idempotencyKey) {
        String source = evaluatorCode(sourceCode);
        String target = evaluatorCode(targetCode);
        if (source.equals(target)) throw new PushQualityFailure(BAD_REQUEST, "PUSH_EVALUATOR_CLONE_NEW_CODE_REQUIRED");
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 200)
            throw new PushQualityFailure(BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED");
        String name = label.strip();
        String summary = description.strip();
        String keyHash = hash(idempotencyKey.strip());
        String fingerprint;
        try {
            fingerprint = hash(mapper.writeValueAsString(List.of(source, sourceVersionId.toString(), target, name, summary)));
        } catch (Exception error) {
            throw new IllegalArgumentException("Invalid clone request", error);
        }
        return permissions.requireAdminControlPlane(PROMPT_EDIT)
            .then(actors.requireCurrentActor().onErrorMap(
                AccessDeniedException.class,
                ignored -> new PushQualityFailure(UNAUTHORIZED, "PUSH_GLOBAL_EVALUATOR_TRUSTED_ACTOR_REQUIRED")
            ))
            .flatMap(identity -> {
                String actor = identity.userId();
                if (actor.isBlank())
                    return Mono.error(new PushQualityFailure(UNAUTHORIZED, "PUSH_GLOBAL_EVALUATOR_TRUSTED_ACTOR_REQUIRED"));
                String scopedKey = hash(actor + ":" + keyHash);
                return clones.lockCommand(actor, keyHash)
                    .then(clones.findCommand(actor, keyHash))
                    .flatMap(stored -> stored.requestFingerprint().equals(fingerprint)
                        ? Mono.just(stored.source())
                        : Mono.error(new PushQualityFailure(CONFLICT, "IDEMPOTENCY_KEY_REUSED")))
                    .switchIfEmpty(Mono.defer(() -> catalog.version(source, sourceVersionId)
                        .flatMap(version -> catalog.createDefinition(target, version.familyCode(), name, summary,
                                LifecycleState.DRAFT, "clone-definition-" + scopedKey)
                            .flatMap(definition -> catalog.createVersion(target, null, definition.etag(),
                                "clone-version-" + scopedKey, version.content(), version.modelConfiguration(), version.runtimeConfiguration()))
                            .flatMap(created -> clones.save(new CloneSource(target, created.versionId(), source,
                                    sourceVersionId, version.version(), version.contentDigest(), version.promptDigest(), actor, clock.instant()),
                                keyHash, fingerprint)))));
            });
    }

    public Mono<CloneSourceResponse> source(UUID projectId, String targetCode) {
        String target = evaluatorCode(targetCode);
        return reader.definition(projectId, target).then(clones.findSource(target))
            .map(CloneSourceResponse::new).defaultIfEmpty(new CloneSourceResponse(null));
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("Clone digest unavailable", error);
        }
    }
}
