package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.evaluatorCode;

@Service
public final class PushEvaluatorMetadataHistoryService {
    public record Page(String contractVersion, UUID projectId, String evaluatorCode,
                       Instant definitionCreatedAt, Instant recordingStartedAt,
                       List<PushEvaluatorMetadataHistoryPort.Change> items,
                       Long nextBeforeRevision) {
    }

    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorMetadataHistoryPort history;

    public PushEvaluatorMetadataHistoryService(PushProjectScopeAuthorizer projects,
                                               PushPermissionPort permissions, PushGlobalEvaluatorPort evaluators,
                                               PushEvaluatorMetadataHistoryPort history) {
        this.projects = Objects.requireNonNull(projects);
        this.permissions = Objects.requireNonNull(permissions);
        this.evaluators = Objects.requireNonNull(evaluators);
        this.history = Objects.requireNonNull(history);
    }

    public Mono<Page> read(UUID projectId, String rawCode, Long beforeRevision, int limit,
                           Instant expectedDefinitionCreatedAt) {
        return Mono.defer(() -> {
            final String code;
            try {
                code = evaluatorCode(rawCode);
                if (projectId == null || limit < 1 || limit > 100
                    || beforeRevision != null && (beforeRevision < 1 || expectedDefinitionCreatedAt == null))
                    throw new IllegalArgumentException();
            } catch (IllegalArgumentException invalid) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST, "EVALUATOR_METADATA_HISTORY_QUERY_INVALID"));
            }
            return projects.requireProjectAccess(projectId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "PROJECT_NOT_FOUND")))
                .flatMap(identity -> permissions.require(PROFILE_READ))
                .then(Mono.defer(() -> evaluators.findDefinition(code)))
                .filter(definition -> code.equals(definition.evaluatorCode()))
                .switchIfEmpty(Mono.error(expectedDefinitionCreatedAt != null ? identityChanged()
                    : new PushQualityFailure(NOT_FOUND, "PUSH_GLOBAL_EVALUATOR_NOT_FOUND")))
                .flatMap(definition -> {
                    Instant incarnation = definition.createdAt();
                    if (expectedDefinitionCreatedAt != null && !expectedDefinitionCreatedAt.equals(incarnation)) {
                        return Mono.error(identityChanged());
                    }
                    return Mono.zip(history.recordingStartedAt(),
                            history.list(code, incarnation, beforeRevision == null ? Long.MAX_VALUE : beforeRevision, limit + 1).collectList())
                        .flatMap(parts -> {
                            var all = parts.getT2();
                            boolean hasMore = all.size() > limit;
                            var items = List.copyOf(all.subList(0, Math.min(limit, all.size())));
                            var page = new Page("push-evaluator-metadata-history-v1", projectId, code, incarnation, parts.getT1(), items,
                                hasMore ? items.getLast().definitionRevision() : null);
                            // The query is pinned to immutable incarnation, not the code's current owner.
                            // Recheck after consuming it so a concurrent delete/recreate cannot return a mixed page.
                            return evaluators.findDefinition(code)
                                .filter(current -> code.equals(current.evaluatorCode()) && incarnation.equals(current.createdAt()))
                                .switchIfEmpty(Mono.error(identityChanged()))
                                .thenReturn(page);
                        });
                });
        });
    }

    private static PushQualityFailure identityChanged() {
        return new PushQualityFailure(CONFLICT, "EVALUATOR_METADATA_HISTORY_IDENTITY_CHANGED");
    }
}
