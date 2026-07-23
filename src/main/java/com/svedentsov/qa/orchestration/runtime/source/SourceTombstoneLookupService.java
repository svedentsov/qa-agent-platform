package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Classifies a missing legacy page through its durable Source Registry tombstone. */
@Service
public class SourceTombstoneLookupService {

    private final SourceRegistryRepository repository;
    private final SourceAclEvaluator aclEvaluator;

    public SourceTombstoneLookupService(SourceRegistryRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.aclEvaluator = new SourceAclEvaluator();
    }

    public Mono<SourceFailureCode> classifyMissingKnowledgePage(UUID pageId) {
        Objects.requireNonNull(pageId, "pageId");
        return Mono.deferContextual(context -> {
            if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                return Mono.just(SourceFailureCode.SOURCE_FORBIDDEN);
            }
            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
            if (identity == null) {
                return Mono.just(SourceFailureCode.SOURCE_FORBIDDEN);
            }
            return repository.findLegacyOrigin(SourceOriginType.KNOWLEDGE_PAGE, pageId)
                    .flatMap(origin -> repository.findSourceById(origin.sourceId())
                            .flatMap(source -> classifyAuthorized(origin, source, identity)))
                    .defaultIfEmpty(SourceFailureCode.SOURCE_NOT_FOUND);
        });
    }

    private Mono<SourceFailureCode> classifyAuthorized(
            SourceOriginLink origin,
            AgentSourceRecord source,
            RequestIdentity identity
    ) {
        if (!aclEvaluator.canRead(identity, source)) {
            return Mono.just(SourceFailureCode.SOURCE_FORBIDDEN);
        }
        if (source.deletedAt() != null) {
            return Mono.just(SourceFailureCode.SOURCE_GONE);
        }
        if (origin.versionId() == null) {
            return Mono.just(SourceFailureCode.SOURCE_NOT_FOUND);
        }
        return repository.findVersionById(origin.versionId())
                .filter(version -> source.sourceId().equals(version.sourceId()))
                .map(version -> version.status() == SourceLifecycleStatus.DELETED
                                || version.deletedAt() != null
                        ? SourceFailureCode.SOURCE_GONE
                        : SourceFailureCode.SOURCE_NOT_FOUND)
                .defaultIfEmpty(SourceFailureCode.SOURCE_NOT_FOUND);
    }
}
