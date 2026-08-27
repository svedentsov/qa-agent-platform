package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationService;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedSelection;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Capabilities;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.InvestigationResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Legends;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Selection;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Snapshot;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushQualityInvestigationControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "87000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "88000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-29T12:00:00Z"
    );
    private static final String TOKEN = "a".repeat(64);
    private static final String SELECTION_ID = "b".repeat(64);

    @Test
    void returnsSnapshotEtagAndHonoursConditionalRequest() {
        PushQualityInvestigationService service = mock(
            PushQualityInvestigationService.class
        );
        PushQualityInvestigationController controller =
            new PushQualityInvestigationController(service);
        InvestigationResponse payload = response();
        when(service.investigate(any(), any()))
            .thenReturn(Mono.just(payload));

        StepVerifier.create(controller.investigation(
                PROJECT_ID,
                90,
                "batch",
                null,
                "previous-compatible",
                null,
                "macro",
                "delta",
                null
            ))
            .assertNext(response -> {
                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                assertThat(response.getHeaders().getETag())
                    .isEqualTo('"' + TOKEN + '"');
                assertThat(response.getHeaders().getCacheControl())
                    .isEqualTo("no-store");
                assertThat(response.getBody()).isSameAs(payload);
            })
            .verifyComplete();

        StepVerifier.create(controller.investigation(
                PROJECT_ID,
                90,
                "batch",
                null,
                "previous-compatible",
                null,
                "macro",
                "delta",
                '"' + TOKEN + '"'
            ))
            .assertNext(response -> {
                assertThat(response.getStatusCode())
                    .isEqualTo(HttpStatus.NOT_MODIFIED);
                assertThat(response.getBody()).isNull();
            })
            .verifyComplete();
    }

    @Test
    void rejectsMalformedOpaqueIdsBeforeCallingService() {
        PushQualityInvestigationService service = mock(
            PushQualityInvestigationService.class
        );
        PushQualityInvestigationController controller =
            new PushQualityInvestigationController(service);

        StepVerifier.create(controller.affectedRows(
                PROJECT_ID,
                "not-an-id",
                TOKEN,
                0,
                25,
                "attention-first"
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(error.getMessage()).isEqualTo(
                    "Некорректный selectionId"
                );
            })
            .verify();
        verifyNoInteractions(service);
    }

    @Test
    void mapsDashedAffectedRowsSort() {
        PushQualityInvestigationService service = mock(
            PushQualityInvestigationService.class
        );
        PushQualityInvestigationController controller =
            new PushQualityInvestigationController(service);
        AffectedRowsResponse payload = new AffectedRowsResponse(
            "push-quality-investigation-v1",
            TOKEN,
            new AffectedSelection(
                SELECTION_ID,
                RUN_ID,
                "evaluator:RU_TONE_PUSH",
                "EVALUATOR",
                List.of("RU_TONE_PUSH"),
                "push-quality-investigation-affected-v1"
            ),
            0,
            25,
            0,
            0,
            List.of()
        );
        when(service.affectedRows(
            PROJECT_ID,
            TOKEN,
            SELECTION_ID,
            0,
            25,
            com.svedentsov.qa.pushquality.domain
                .PushQualityInvestigationContracts.AffectedRowsSort
                .ROW_NUMBER_ASC
        )).thenReturn(Mono.just(payload));

        StepVerifier.create(controller.affectedRows(
                PROJECT_ID,
                SELECTION_ID,
                TOKEN,
                0,
                25,
                "row-number-asc"
            ))
            .assertNext(response -> {
                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                assertThat(response.getHeaders().getCacheControl())
                    .isEqualTo("no-store");
                assertThat(response.getBody()).isSameAs(payload);
            })
            .verifyComplete();
    }

    private static InvestigationResponse response() {
        return new InvestigationResponse(
            "push-quality-investigation-v1",
            "push-quality-investigation-anomaly-v1",
            new Snapshot(
                TOKEN,
                NOW,
                NOW.minusSeconds(30),
                NOW.plusSeconds(900),
                true
            ),
            new Capabilities(
                false,
                false,
                true,
                false,
                false,
                true,
                true
            ),
            new Selection(
                90,
                NOW.minusSeconds(90L * 24 * 60 * 60),
                NOW,
                "batch",
                "previous-compatible",
                "macro",
                "delta",
                RUN_ID,
                null,
                "NO_BASELINE",
                "NO_BASELINE"
            ),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            new Legends(List.of(), List.of(), List.of())
        );
    }
}
