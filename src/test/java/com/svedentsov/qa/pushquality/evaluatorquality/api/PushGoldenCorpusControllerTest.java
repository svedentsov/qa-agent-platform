package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenCorpusPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenCorpusService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.multipart.FilePart;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenCorpusControllerTest {

    private static final UUID PROJECT = UUID.fromString(
        "76010000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76010000-0000-4000-8000-000000000002"
    );
    private static final UUID CANDIDATE = UUID.fromString(
        "76010000-0000-4000-8000-000000000003"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-01T00:00:00Z"
    );

    @Test
    void importsMultipartOnlyBehindCommandGateAndReturnsNoRawContent() {
        PushGoldenCorpusService service = mock(PushGoldenCorpusService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        FilePart file = mock(FilePart.class);
        when(file.filename()).thenReturn("closed-golden.csv");
        when(file.content()).thenReturn(Flux.empty());
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        UUID importId = UUID.randomUUID();
        when(service.importCorpus(
            eq(PROJECT), eq(PROGRAM), eq(7L), eq(NOW), any(),
            eq("golden-import-key-0001"), eq(null)
        )).thenReturn(Mono.just(new PushGoldenCorpusPort.CorpusImportReceipt(
            importId, PROGRAM, PROJECT, "NEAR_REVIEW_REQUIRED",
            "a".repeat(64), 120, 118, 2, 3, "b".repeat(64),
            8, NOW, false
        )));
        PushGoldenCorpusController controller =
            new PushGoldenCorpusController(service, capabilities);

        var response = controller.importCorpus(
            PROJECT, PROGRAM, "\"7\"", "golden-import-key-0001",
            NOW.toString(), null, Mono.just(file)
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"8\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().artifactSha256()).isEqualTo("a".repeat(64));
        assertThat(response.getBody().nearCandidateCount()).isEqualTo(3);
        assertThat(response.getBody().toString())
            .doesNotContain("push_title")
            .doesNotContain("push_text");
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    @Test
    void returnsHashOnlyCandidateQueueWithoutCommandGate() {
        PushGoldenCorpusService service = mock(PushGoldenCorpusService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(service.overlapCandidates(PROJECT, PROGRAM, true))
            .thenReturn(Flux.just(new PushGoldenCorpusPort.OverlapCandidate(
                CANDIDATE, PROGRAM, UUID.randomUUID(), 4, "golden-4",
                "EXISTING_DATASET", "dataset:one:item:two",
                "c".repeat(64), 0.91, "PENDING", 1, NOW
            )));
        PushGoldenCorpusController controller =
            new PushGoldenCorpusController(service, capabilities);

        var response = controller.candidates(PROJECT, PROGRAM, true).block();

        assertThat(response).isNotNull();
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).singleElement().satisfies(value -> {
            assertThat(value.candidateHash()).isEqualTo("c".repeat(64));
            assertThat(value.similarity()).isEqualTo(0.91);
        });
        verifyNoInteractions(capabilities);
    }

    @Test
    void disabledCommandGateNeverWritesNearMatchDecision() {
        PushGoldenCorpusService service = mock(PushGoldenCorpusService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.error(new IllegalStateException("disabled")));
        PushGoldenCorpusController controller =
            new PushGoldenCorpusController(service, capabilities);

        StepVerifier.create(controller.decide(
                PROJECT, PROGRAM, CANDIDATE, "1",
                "golden-review-key-0001", null,
                new PushGoldenCorpusController.GoldenOverlapDecisionRequestV1(
                    "ACCEPT_NOT_DUPLICATE",
                    "Проверено вручную двумя независимыми способами."
                )
            ))
            .expectErrorMessage("disabled")
            .verify();

        verifyNoInteractions(service);
    }
}
