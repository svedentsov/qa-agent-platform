package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.ingestion.PushIngestionRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidenceBuilder;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushCsvIngestionIsolationCaptureTest {
    @Test
    void capturesTheSelectedCorrectionNotTheOriginalCsvFields() {
        Fixture fixture = fixture(true, true, false);
        assertThat(fixture.service.process(fixture.job).block().reasonCode()).isEqualTo("CSV_INGESTED");
        var expected = PushGoldenIsolationEvidenceBuilder.build(fixture.context.projectId(), fixture.corrected);
        assertThat(fixture.repository.evidence).containsOnlyKeys(fixture.context.selectedCorrection().contentRevisionId());
        assertThat(fixture.repository.evidence.values()).containsExactly(expected);
        assertThat(fixture.repository.rows.getFirst().contentHash()).isEqualTo(expected.fullContentHash());
    }

    @Test
    void leavesOrdinaryProjectsOnTheExistingNoEvidencePath() {
        Fixture fixture = fixture(false, false, false);
        assertThat(fixture.service.process(fixture.job).block().reasonCode()).isEqualTo("CSV_INGESTED");
        assertThat(fixture.repository.rows).hasSize(1);
        assertThat(fixture.repository.evidence).isEmpty();
        assertThat(fixture.repository.captureCalls).isZero();
    }

    @Test
    void correctionHashMismatchDoesNotReachEvidencePersistence() {
        Fixture fixture = fixture(true, true, true);
        assertThatThrownBy(() -> fixture.service.process(fixture.job).block())
            .hasMessageContaining("CORRECTED_RUN_CONTENT_SNAPSHOT_MISMATCH");
        assertThat(fixture.repository.captureCalls).isZero();
        assertThat(fixture.repository.rows).isEmpty();
    }

    private static Fixture fixture(boolean golden, boolean correction, boolean invalidHash) {
        UUID project = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID root = UUID.randomUUID();
        UUID parent = UUID.randomUUID();
        Instant now = Instant.parse("2026-09-08T10:00:00Z");
        var corrected = new NormalizedContent("Corrected title", "Corrected body", "Corrected insight", "Corrected reason");
        SelectedCorrection selected = correction ? new SelectedCorrection(parent, forRunRow(parent, 1, "row"),
            forRunRow(root, 1, "origin"), UUID.randomUUID(), UUID.randomUUID(), 1, "b".repeat(64),
            invalidHash ? "0".repeat(64) : PushContentFingerprints.normalizedContentHash(corrected), "pushquality://corrected") : null;
        var context = new IngestionContext(run, project, root, correction ? RunType.ROW_CORRECTION : RunType.INITIAL,
            "test-owner", "pushquality://source", InputSchemaSnapshot.v2(), 1, 1, "a".repeat(64), now, selected);
        var job = new ClaimedJob(run, project, RunStatus.VALIDATING, 0, 1, "test-worker", UUID.randomUUID(), now.plusSeconds(600));
        var repository = new CaptureRepository(context, golden);
        var artifacts = mock(PushArtifactStorePort.class);
        var parser = mock(PushCsvParserPort.class);
        when(artifacts.streamSource(any(), any(), any())).thenReturn(Flux.empty());
        when(parser.rows(any(), any())).thenReturn(Flux.just(
            new CsvRow(1, "test-recipient", "Original insight", "Original reason", "Original title", "Original body")));
        when(artifacts.readContentRevision(any(), any(), any())).thenReturn(Mono.just(corrected));
        when(artifacts.stageNormalizedRow(any(), any(), any(), any(), any()))
            .thenReturn(Mono.just(new StoredArtifact("pushquality://staged", "c".repeat(64), 100)));
        when(artifacts.deleteStagedNormalizedRows(any(), any(), any(), any())).thenReturn(Mono.empty());
        var service = new PushCsvIngestionService(artifacts, parser, repository, (projectId, recipient) -> "b".repeat(64));
        return new Fixture(context, job, corrected, repository, service);
    }

    private static final class CaptureRepository implements PushIngestionRepositoryPort {
        private final IngestionContext context;
        private final boolean golden;
        private List<IngestedRow> rows = List.of();
        private Map<UUID, PushGoldenIsolationEvidence> evidence = Map.of();
        private int captureCalls;

        private CaptureRepository(IngestionContext context, boolean golden) { this.context = context; this.golden = golden; }
        public Mono<IngestionContext> loadContext(UUID project, UUID run) { return Mono.just(context); }
        public Mono<Boolean> requiresIsolationEvidence(UUID project) { return Mono.just(golden); }
        public Mono<Boolean> verifyPersistedCorrection(IngestionContext ignored) { return Mono.just(false); }
        public Mono<Long> countRows(UUID project, UUID run) { return Mono.just((long) rows.size()); }
        public Mono<Void> persistRows(ClaimedJob job, IngestionContext ignored, List<IngestedRow> rows, IngestionArtifactBatch artifacts) {
            this.rows = List.copyOf(rows);
            return Mono.empty();
        }
        public Mono<Void> persistRows(ClaimedJob job, IngestionContext ignored, List<IngestedRow> rows,
            IngestionArtifactBatch artifacts, Map<UUID, PushGoldenIsolationEvidence> evidence) {
            captureCalls++;
            assertThat(evidence).hasSize(rows.size());
            assertThatThrownBy(evidence::clear).isInstanceOf(UnsupportedOperationException.class);
            evidence.values().forEach(PushGoldenIsolationEvidenceBuilder::verify);
            this.evidence = evidence;
            this.rows = List.copyOf(rows);
            return Mono.empty();
        }
    }

    private record Fixture(IngestionContext context, ClaimedJob job, NormalizedContent corrected,
        CaptureRepository repository, PushCsvIngestionService service) { }
}
