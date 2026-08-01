package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SourceState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .RowSelection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .SourceRowSummary;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .StoredSourceRowSummary;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

/** Authorized one-query, bounded-artifact source-row projection. */
@Service
public final class PushSourceRowSummaryService {

    static final int ARTIFACT_READ_CONCURRENCY = 8;
    private static final String ROW_NOT_FOUND =
            "Push evaluation row not found";

    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;
    private final PushSourceRowSummaryPort summaries;
    private final PushArtifactStorePort artifacts;

    public PushSourceRowSummaryService(
            PushProjectScopeAuthorizer authorizer,
            PushRunRepositoryPort runs,
            PushSourceRowSummaryPort summaries,
            PushArtifactStorePort artifacts
    ) {
        this.authorizer = Objects.requireNonNull(
                authorizer,
                "authorizer"
        );
        this.runs = Objects.requireNonNull(runs, "runs");
        this.summaries = Objects.requireNonNull(summaries, "summaries");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
    }

    public Mono<PushSourceRowSummaryPage> load(
            RowsPage rows,
            Instant dataWatermark
    ) {
        Objects.requireNonNull(rows, "rows");
        List<RowSelection> selections = IntStream.range(
                        0,
                        rows.items().size()
                )
                .mapToObj(index -> new RowSelection(
                        index,
                        rows.items().get(index).rowId(),
                        rows.items().get(index).latestRowEvaluationId()
                ))
                .toList();
        return authorized(rows.runId())
                .flatMap(run -> selections.isEmpty()
                        ? Mono.just(new PushSourceRowSummaryPage(
                                rows,
                                List.of()
                        ))
                        : summaries.find(
                                run.projectId(),
                                run.id(),
                                selections,
                                dataWatermark
                        )
                        .flatMap(stored -> renderPage(
                                run.projectId(),
                                rows,
                                selections,
                                stored
                        )))
                .onErrorMap(
                        NotFoundException.class,
                        ignored -> notFound()
                );
    }

    private Mono<PushSourceRowSummaryPage> renderPage(
            UUID projectId,
            RowsPage rows,
            List<RowSelection> selections,
            List<StoredSourceRowSummary> stored
    ) {
        validateSelection(selections, stored);
        return Flux.fromIterable(stored)
                .flatMapSequential(
                        value -> render(projectId, value),
                        ARTIFACT_READ_CONCURRENCY,
                        1
                )
                .collectList()
                .map(values -> new PushSourceRowSummaryPage(rows, values));
    }

    private Mono<SourceRowSummary> render(
            UUID projectId,
            StoredSourceRowSummary stored
    ) {
        String maskedUserId = PushRowPrivacyProjection.maskedUserId(
                stored.userIdHmac()
        );
        if (stored.rowEvaluationId() == null) {
            return Mono.just(new SourceRowSummary(
                    stored.rowId(),
                    null,
                    maskedUserId,
                    stored.sourceState(),
                    unprocessedVisibility(stored),
                    null
            ));
        }
        if (stored.sourceState() != SourceState.AVAILABLE
                || stored.contentVisibility()
                != ContentVisibility.AVAILABLE) {
            return Mono.just(new SourceRowSummary(
                    stored.rowId(),
                    stored.rowEvaluationId(),
                    maskedUserId,
                    stored.sourceState(),
                    DetailContentVisibility.EXPIRED,
                    null
            ));
        }
        Set<ContentField> sensitiveFields =
                PushRowPrivacyProjection.effectiveSensitiveFields(
                        stored.hasSensitiveFinding(),
                        stored.sensitiveFields()
                );
        DetailContentVisibility visibility = sensitiveFields.isEmpty()
                ? DetailContentVisibility.FULL
                : DetailContentVisibility.MASKED;
        String locator = "pushquality://projects/" + projectId
                + "/runs/" + stored.contentArtifactRunId()
                + "/normalized/" + stored.contentArtifactId();
        return artifacts.readContentRevision(
                        projectId,
                        stored.contentArtifactRunId(),
                        locator
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Stored Push Quality content artifact is missing"
                )))
                .map(content -> {
                    String actualHash = PushContentFingerprints
                            .normalizedContentHash(content);
                    if (!stored.contentHash().equals(actualHash)) {
                        throw new IllegalStateException(
                                "Stored Push Quality content hash is invalid"
                        );
                    }
                    return new SourceRowSummary(
                            stored.rowId(),
                            stored.rowEvaluationId(),
                            maskedUserId,
                            stored.sourceState(),
                            visibility,
                            PushRowPrivacyProjection.contentProjection(
                                    content,
                                    visibility,
                                    sensitiveFields
                            )
                    );
                });
    }

    private Mono<Run> authorized(UUID runId) {
        return runs.findById(runId)
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(run -> authorizer
                        .requireProjectAccess(run.projectId())
                        .thenReturn(run));
    }

    private static void validateSelection(
            List<RowSelection> selections,
            List<StoredSourceRowSummary> stored
    ) {
        if (stored == null || selections.size() != stored.size()) {
            throw notFound();
        }
        for (int index = 0; index < selections.size(); index++) {
            RowSelection expected = selections.get(index);
            StoredSourceRowSummary actual = stored.get(index);
            if (!expected.rowId().equals(actual.rowId())
                    || !Objects.equals(
                    expected.rowEvaluationId(),
                    actual.rowEvaluationId()
            )) {
                throw notFound();
            }
        }
    }

    private static DetailContentVisibility unprocessedVisibility(
            StoredSourceRowSummary stored
    ) {
        if (stored.sourceState() != SourceState.AVAILABLE
                || stored.contentVisibility()
                != ContentVisibility.AVAILABLE) {
            return DetailContentVisibility.EXPIRED;
        }
        return DetailContentVisibility.FULL;
    }

    private static NotFoundException notFound() {
        return new NotFoundException(ROW_NOT_FOUND);
    }
}
