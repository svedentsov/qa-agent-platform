package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact
        .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .ReviewState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SourceState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .RowSelection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .StoredSourceRowSummary;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushSourceRowSummaryServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "67000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "67000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW =
            Instant.parse("2026-08-02T00:15:00Z");
    private static final Instant WATERMARK = NOW.minusSeconds(5);
    private static final NormalizedContent CONTENT = new NormalizedContent(
            "Private title",
            "Private description"
    );
    private static final String CONTENT_HASH = PushContentFingerprints
            .normalizedContentHash(CONTENT);

    private PushProjectScopeAuthorizer authorizer;
    private PushRunRepositoryPort runs;
    private PushSourceRowSummaryPort summaries;
    private PushArtifactStorePort artifacts;
    private PushSourceRowSummaryService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        runs = mock(PushRunRepositoryPort.class);
        summaries = mock(PushSourceRowSummaryPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        service = new PushSourceRowSummaryService(
                authorizer,
                runs,
                summaries,
                artifacts
        );
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run()));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
                Mono.just(RequestIdentity.authenticated(
                        "reviewer",
                        "auth0|reviewer",
                        List.of("USER"),
                        List.of(),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                ))
        );
    }

    @Test
    void pageOfTwoHundredUsesOneBulkReadAndBoundedArtifactReads() {
        RowsPage page = page(200);
        List<StoredSourceRowSummary> stored = page.items().stream()
                .map(item -> stored(
                        item.rowId(),
                        item.latestRowEvaluationId(),
                        SourceState.AVAILABLE,
                        ContentVisibility.AVAILABLE,
                        false,
                        Set.of()
                ))
                .toList();
        when(summaries.find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyList(),
                eq(WATERMARK)
        )).thenReturn(Mono.just(stored));
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyString()
        )).thenAnswer(ignored -> Mono.defer(() -> {
            int current = active.incrementAndGet();
            maximum.accumulateAndGet(current, Math::max);
            return Mono.delay(Duration.ofMillis(2))
                    .map(tick -> {
                        active.decrementAndGet();
                        return CONTENT;
                    });
        }));

        var result = service.load(page, WATERMARK)
                .block(Duration.ofSeconds(10));

        assertThat(result).isNotNull();
        assertThat(result.summaries()).hasSize(200);
        assertThat(result.summaries())
                .allSatisfy(summary -> {
                    assertThat(summary.maskedUserId())
                            .startsWith("u-***-");
                    assertThat(summary.content()).isNotNull();
                    assertThat(summary.content().title())
                            .isEqualTo(CONTENT.title());
                });
        assertThat(maximum.get()).isBetween(
                2,
                PushSourceRowSummaryService.ARTIFACT_READ_CONCURRENCY
        );
        verify(summaries, times(1)).find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyList(),
                eq(WATERMARK)
        );
        verify(artifacts, times(200)).readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyString()
        );
    }

    @Test
    void unprocessedRowProjectsOriginalSourceContentWithItsPendingStatus() {
        RowItem pending = new RowItem(
                UUID.fromString("67000000-0000-0000-0000-000000000099"),
                1,
                null,
                null,
                null,
                null,
                false,
                SemanticState.NOT_REQUESTED,
                ReviewState.UNREVIEWED,
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                0,
                0,
                null,
                null,
                null,
                null,
                NOW
        );
        RowsPage page = new RowsPage(
                RUN_ID,
                0,
                20,
                1,
                1,
                List.of(pending)
        );
        when(summaries.find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyList(),
                eq(WATERMARK)
        )).thenReturn(Mono.just(List.of(stored(
                pending.rowId(),
                null,
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                false,
                Set.of()
        ))));
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyString()
        )).thenReturn(Mono.just(CONTENT));

        var result = service.load(page, WATERMARK).block();

        assertThat(result).isNotNull();
        assertThat(result.summaries().getFirst().rowEvaluationId()).isNull();
        assertThat(result.summaries().getFirst().contentVisibility())
                .isEqualTo(DetailContentVisibility.FULL);
        assertThat(result.summaries().getFirst().content().title())
                .isEqualTo(CONTENT.title());
        assertThat(result.summaries().getFirst().content().description())
                .isEqualTo(CONTENT.description());
    }

    @Test
    void appliesDetailMaskingFallbackAndSkipsExpiredArtifacts() {
        RowsPage page = page(3);
        RowItem titleMasked = page.items().get(0);
        RowItem fallbackMasked = page.items().get(1);
        RowItem expired = page.items().get(2);
        when(summaries.find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyList(),
                eq(WATERMARK)
        )).thenReturn(Mono.just(List.of(
                stored(
                        titleMasked.rowId(),
                        titleMasked.latestRowEvaluationId(),
                        SourceState.AVAILABLE,
                        ContentVisibility.AVAILABLE,
                        true,
                        Set.of(ContentField.TITLE)
                ),
                stored(
                        fallbackMasked.rowId(),
                        fallbackMasked.latestRowEvaluationId(),
                        SourceState.AVAILABLE,
                        ContentVisibility.AVAILABLE,
                        true,
                        Set.of()
                ),
                stored(
                        expired.rowId(),
                        expired.latestRowEvaluationId(),
                        SourceState.EXPIRED,
                        ContentVisibility.EXPIRED,
                        false,
                        Set.of()
                )
        )));
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyString()
        )).thenReturn(Mono.just(CONTENT));

        var result = service.load(page, WATERMARK).block();

        assertThat(result).isNotNull();
        assertThat(result.summaries().get(0).contentVisibility())
                .isEqualTo(DetailContentVisibility.FULL);
        assertThat(result.summaries().get(0).content().title())
                .isEqualTo(CONTENT.title());
        assertThat(result.summaries().get(0).content().description())
                .isEqualTo(CONTENT.description());
        assertThat(result.summaries().get(1).content().title())
                .isEqualTo(CONTENT.title());
        assertThat(result.summaries().get(1).content().description())
                .isEqualTo(CONTENT.description());
        assertThat(result.summaries().get(2).contentVisibility())
                .isEqualTo(DetailContentVisibility.EXPIRED);
        assertThat(result.summaries().get(2).content()).isNull();
        verify(artifacts, times(2)).readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyString()
        );
    }

    @Test
    void rejectsARevisionThatDoesNotMatchTheSelectedPageIdentity() {
        RowsPage page = page(1);
        RowItem row = page.items().getFirst();
        when(summaries.find(
                eq(PROJECT_ID),
                eq(RUN_ID),
                anyList(),
                any()
        )).thenReturn(Mono.just(List.of(new StoredSourceRowSummary(
                row.rowId(),
                null,
                "a".repeat(64),
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                RUN_ID,
                row.rowId(),
                CONTENT_HASH,
                false,
                Set.of()
        ))));

        assertThatThrownBy(() -> service.load(page, null).block())
                .isInstanceOf(NotFoundException.class);
        verify(artifacts, never()).readContentRevision(
                any(),
                any(),
                anyString()
        );
    }

    private static RowsPage page(int size) {
        List<RowItem> items = IntStream.range(0, size)
                .mapToObj(PushSourceRowSummaryServiceTest::row)
                .toList();
        return new RowsPage(
                RUN_ID,
                0,
                size,
                size,
                1,
                items
        );
    }

    private static RowItem row(int index) {
        UUID rowId = new UUID(0x6700000000000000L, index + 100L);
        UUID evaluationId = new UUID(
                0x6700000000000000L,
                index + 1_000L
        );
        return new RowItem(
                rowId,
                index + 1,
                Verdict.REVIEW,
                Verdict.REVIEW,
                null,
                null,
                false,
                null,
                0,
                false,
                SemanticState.RUNNING,
                ReviewState.UNREVIEWED,
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                0,
                0,
                evaluationId,
                evaluationId,
                1,
                RowEvaluationStatus.EVALUATING,
                NOW
        );
    }

    private static StoredSourceRowSummary stored(
            UUID rowId,
            UUID evaluationId,
            SourceState sourceState,
            ContentVisibility visibility,
            boolean sensitive,
            Set<ContentField> sensitiveFields
    ) {
        return new StoredSourceRowSummary(
                rowId,
                evaluationId,
                "%064x".formatted(rowId.getLeastSignificantBits()),
                sourceState,
                visibility,
                RUN_ID,
                rowId,
                CONTENT_HASH,
                sensitive,
                sensitiveFields
        );
    }

    private static Run run() {
        return new Run(
                RUN_ID,
                PROJECT_ID,
                "owner",
                "pushquality://source",
                "d".repeat(64),
                new Preflight(
                        PreflightStatus.READY,
                        "UTF-8",
                        ",",
                        List.of("user_id", "title", "description"),
                        200,
                        20,
                        List.of(),
                        new ColumnMapping(
                                "user_id",
                                "title",
                                "description"
                        ),
                        List.of()
                ),
                UUID.randomUUID(),
                1,
                RunStatus.EVALUATING,
                0.5,
                200,
                100,
                null,
                null,
                0,
                NOW.minusSeconds(30),
                NOW.minusSeconds(29),
                NOW.minusSeconds(20),
                NOW.minusSeconds(5),
                null,
                null,
                RunType.INITIAL,
                2,
                "e".repeat(64),
                "f".repeat(64)
        );
    }
}
