package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenSourceIntentFidelity;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenSourceIntentFidelityCommandService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenSourceIntentFidelityControllerTest {
    private static final UUID PROJECT = UUID.fromString(
        "87020000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "87020000-0000-4000-8000-000000000002"
    );
    private static final UUID DATASET = UUID.fromString(
        "87020000-0000-4000-8000-000000000003"
    );
    private static final UUID WAVE = UUID.fromString(
        "87020000-0000-4000-8000-000000000004"
    );
    private static final UUID SOURCE = UUID.fromString(
        "87020000-0000-4000-8000-000000000005"
    );
    private static final UUID INTENT_EVENT = UUID.fromString(
        "87020000-0000-4000-8000-000000000006"
    );
    private static final UUID OBSERVATION = UUID.fromString(
        "87020000-0000-4000-8000-000000000007"
    );
    private static final String CONTENT_HASH = "a".repeat(64);
    private static final String EVIDENCE_HASH = "b".repeat(64);

    private final PushGoldenSourceIntentFidelityCommandService commands = mock(
        PushGoldenSourceIntentFidelityCommandService.class
    );
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToController(
                new PushGoldenSourceIntentFidelityController(commands)
            )
            .webFilter(new PushQualityFailureApiMapper())
            .build();
    }

    @Test
    void acceptsOnlyMetadataAndReturnsAnObservationReceiptNotGateApproval() {
        when(commands.record(
            eq(PROJECT),
            eq(DATASET),
            eq("\"7\""),
            any()
        )).thenReturn(Mono.just(receipt()));

        client.post()
            .uri(path())
            .header("If-Match", "\"7\"")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(validJson())
            .exchange()
            .expectStatus().isCreated()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals("ETag", "\"7\"")
            .expectBody()
            .jsonPath("$.observationId").isEqualTo(OBSERVATION.toString())
            .jsonPath("$.verdict").isEqualTo("MATCH")
            .jsonPath("$.reviewerRole").isEqualTo("REVIEWER_A")
            .jsonPath("$.datasetRevision").isEqualTo(7)
            .jsonPath("$.waveRevision").isEqualTo(3)
            .jsonPath("$.source").doesNotExist()
            .jsonPath("$.sourceContent").doesNotExist()
            .jsonPath("$.oracle").doesNotExist()
            .jsonPath("$.model").doesNotExist()
            .jsonPath("$.observedContentSha256").doesNotExist()
            .jsonPath("$.evidenceHash").doesNotExist()
            .jsonPath("$.observedAt").doesNotExist()
            .jsonPath("$.ready").doesNotExist();

        var command = org.mockito.ArgumentCaptor.forClass(
            PushGoldenSourceIntentFidelityCommandService.RecordObservationCommand.class
        );
        verify(commands).record(eq(PROJECT), eq(DATASET), eq("\"7\""), command.capture());
        assertThat(command.getValue().programId()).isEqualTo(PROGRAM);
        assertThat(command.getValue().waveId()).isEqualTo(WAVE);
        assertThat(command.getValue().sourceItemId()).isEqualTo(SOURCE);
        assertThat(command.getValue().intentEventId()).isEqualTo(INTENT_EVENT);
        assertThat(command.getValue().verdict()).isEqualTo(
            PushGoldenSourceIntentFidelity.Verdict.MATCH
        );
        assertThat(command.getValue().toString()).doesNotContain(CONTENT_HASH);
    }

    @Test
    void rejectsClientSuppliedIdentityTimeAndUnknownNestedMetadataBeforeTheCommandService() {
        Map<String, Object> observedAt = new LinkedHashMap<>(validJson());
        observedAt.put("observedAt", "2026-09-19T00:00:00Z");
        client.post()
            .uri(path())
            .header("If-Match", "7")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(observedAt)
            .exchange()
            .expectStatus().isBadRequest();

        Map<String, Object> observerIdentity = new LinkedHashMap<>(validJson());
        observerIdentity.put("observerUserId", OBSERVATION);
        client.post()
            .uri(path())
            .header("If-Match", "7")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(observerIdentity)
            .exchange()
            .expectStatus().isBadRequest();

        Map<String, Object> nested = new LinkedHashMap<>(validJson());
        nested.put("metadata", Map.of("untrusted", true));
        client.post()
            .uri(path())
            .header("If-Match", "7")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(nested)
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(commands);
    }

    @Test
    void returnsOnlyTheStableFailureCodeWhenFidelityCannotBeProved() {
        when(commands.record(eq(PROJECT), eq(DATASET), eq("7"), any())).thenReturn(
            Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                "SOURCE_INTENT_FIDELITY_NOT_REACHED"
            ))
        );

        client.post()
            .uri(path())
            .header("If-Match", "7")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(validJson())
            .exchange()
            .expectStatus().isEqualTo(409)
            .expectBody()
            .jsonPath("$.source").doesNotExist()
            .jsonPath("$.sourceContent").doesNotExist()
            .jsonPath("$.oracle").doesNotExist()
            .jsonPath("$.model").doesNotExist()
            .jsonPath("$.observedContentSha256").doesNotExist()
            .jsonPath("$.evidenceHash").doesNotExist();
    }

    private static String path() {
        return "/api/v1/projects/" + PROJECT
            + "/push-quality/golden-datasets/" + DATASET
            + "/source-intent-fidelity/observations";
    }

    private static Map<String, Object> validJson() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("programId", PROGRAM);
        values.put("evaluatorCode", "TOV_DISPUTED_WORD");
        values.put("waveId", WAVE);
        values.put("sourceItemId", SOURCE);
        values.put("intentEventId", INTENT_EVENT);
        values.put("verdict", "MATCH");
        values.put("observedContentSha256", CONTENT_HASH);
        values.put("evidenceHash", EVIDENCE_HASH);
        values.put("waveRevision", 3);
        return values;
    }

    private static PushGoldenSourceIntentFidelityCommandService.ObservationReceipt receipt() {
        return new PushGoldenSourceIntentFidelityCommandService.ObservationReceipt(
            OBSERVATION,
            PROJECT,
            DATASET,
            WAVE,
            SOURCE,
            PushGoldenSourceIntentFidelity.Verdict.MATCH,
            PushGoldenSourceIntentFidelity.ReviewerRole.REVIEWER_A,
            7,
            3,
            Instant.parse("2026-09-19T12:00:00Z")
        );
    }
}
