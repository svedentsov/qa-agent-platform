package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Resolves an uploaded file to its current registry version without exposing ACL or storage
 * columns. Authorization is re-evaluated against the logical source on every read.
 */
@Service
public class SourceFileStatusService {

    private final SourceRegistryRepository repository;
    private final SourceAclEvaluator aclEvaluator;

    @Autowired
    SourceFileStatusService(
            SourceRegistryRepository repository
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.aclEvaluator = new SourceAclEvaluator();
    }

    public Mono<SourceFileStatus> findCurrentForFile(UUID fileId) {
        Objects.requireNonNull(fileId, "fileId");
        return Mono.deferContextual(context -> {
            if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                return Mono.error(new IllegalStateException("Request identity is required"));
            }
            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
            return repository.findLegacyOrigin(SourceOriginType.FILE_METADATA, fileId)
                    .flatMap(origin -> repository.findSourceById(origin.sourceId()))
                    .filter(source -> source.deletedAt() == null && aclEvaluator.canRead(identity, source))
                    .flatMap(source -> {
                        UUID currentVersionId = source.currentVersionId();
                        if (currentVersionId == null) {
                            return Mono.empty();
                        }
                        return repository.findVersionById(currentVersionId)
                                .filter(version -> source.sourceId().equals(version.sourceId()))
                                .map(version -> new SourceFileStatus(
                                        version.toHandle(source),
                                        version.versionNumber()
                                ));
                    });
        });
    }

    public Mono<SourceFileStatus> findCurrentForFile(UUID fileId, RequestIdentity identity) {
        Objects.requireNonNull(identity, "identity");
        return findCurrentForFile(fileId)
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }
}
