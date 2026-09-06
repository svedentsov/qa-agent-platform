package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.NOT_FOUND;

/**
 * Resolves the actual source values of one per-evaluator Golden dataset after
 * project-scoped read authorization. Private artifact coordinates remain an
 * infrastructure concern and are never exposed to the browser.
 */
@Service
public final class PushGoldenDatasetValueService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int ARTIFACT_READ_CONCURRENCY = 8;

    public record Value(
        UUID id,
        int ordinal,
        String sourceKey,
        String title,
        String body,
        String insightTitle,
        String insightDescription,
        List<String> sliceCodes,
        String eligibilityStatus,
        String exclusionReason,
        long revision,
        Instant sourceCreatedAt,
        Instant updatedAt
    ) {
        public Value {
            sliceCodes = List.copyOf(sliceCodes);
        }
    }

    public record Page(
        UUID goldenDatasetId,
        String evaluatorCode,
        int offset,
        int limit,
        long total,
        Integer nextOffset,
        List<Value> items
    ) {
        public Page {
            items = List.copyOf(items);
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetPort datasets;
    private final PushArtifactStorePort artifacts;

    public PushGoldenDatasetValueService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        PushArtifactStorePort artifacts
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
    }

    public Mono<Page> list(
        UUID projectId,
        UUID goldenDatasetId,
        int offset,
        int limit
    ) {
        if (goldenDatasetId == null || offset < 0
            || limit < 1 || limit > MAX_PAGE_SIZE) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_VALUE_PAGE_INVALID"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(datasets.find(projectId, goldenDatasetId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                ))))
            .flatMap(dataset -> Mono.zip(
                datasets.countSourceValues(projectId, goldenDatasetId)
                    .defaultIfEmpty(0L),
                resolveValues(projectId, goldenDatasetId, offset, limit)
            ).map(result -> {
                long total = result.getT1();
                List<Value> values = result.getT2();
                long loadedThrough = (long) offset + values.size();
                Integer nextOffset = loadedThrough < total
                    ? Math.toIntExact(loadedThrough)
                    : null;
                return new Page(
                    goldenDatasetId, dataset.evaluatorCode(), offset, limit,
                    total, nextOffset, values
                );
            }));
    }

    private Mono<List<Value>> resolveValues(
        UUID projectId,
        UUID goldenDatasetId,
        int offset,
        int limit
    ) {
        return datasets.listSourceValues(
                projectId, goldenDatasetId, offset, limit
            )
            .flatMapSequential(reference -> artifacts.readGoldenDatasetSource(
                    projectId, goldenDatasetId, reference.id(),
                    reference.artifactLocator()
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_VALUE_ARTIFACT_UNAVAILABLE"
                )))
                .map(content -> value(reference, content)),
                ARTIFACT_READ_CONCURRENCY,
                1
            )
            .collectList();
    }

    private static Value value(
        PushGoldenDatasetPort.SourceValueReference reference,
        NormalizedContent content
    ) {
        return new Value(
            reference.id(), reference.ordinal(), reference.sourceKey(),
            content.title(), content.description(), content.insightTitle(),
            content.insightDescription(),
            sliceCodes(reference.sliceCodes()),
            reference.eligibilityStatus(), reference.exclusionReason(),
            reference.aggregateRevision(), reference.sourceCreatedAt(),
            reference.updatedAt()
        );
    }

    private static List<String> sliceCodes(JsonNode value) {
        if (value == null || !value.isArray()) return List.of();
        List<String> result = new ArrayList<>();
        value.forEach(item -> {
            String text = item.asText();
            if (text != null && !text.isBlank()) result.add(text);
        });
        return List.copyOf(result);
    }
}
