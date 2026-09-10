package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingRevisionGateReadService;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.State;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.Summary;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.Successor;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.SuccessorState;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.View;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushGoldenWorkingRevisionGateControllerTest {

    @Test
    void returnsPayloadFreeDurableReadinessWithARevisionEtag() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID datasetRevisionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-09-14T05:30:00Z");
        View gate = new View(
            UUID.randomUUID(), projectId, UUID.randomUUID(), datasetId,
            datasetRevisionId, 7, "a".repeat(64), "TOV_LETTER_YO",
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            State.READINESS_PASSED, null,
            new Summary(600, 600, 600, 600, 600, 600, 600),
            2, now.minusSeconds(5), now, now,
            new Successor(UUID.randomUUID(), "b".repeat(64),
                SuccessorState.CONTROL_PENDING, null, null, null, null,
                null, null, null, null, null, 1, now, now, null)
        );
        PushGoldenWorkingRevisionGateReadService service = mock(
            PushGoldenWorkingRevisionGateReadService.class
        );
        when(service.view(projectId, datasetId, datasetRevisionId))
            .thenReturn(Mono.just(gate));

        StepVerifier.create(new PushGoldenWorkingRevisionGateController(service)
                .view(projectId, datasetId, datasetRevisionId))
            .assertNext(response -> {
                assertThat(response.getStatusCode().value()).isEqualTo(200);
                assertThat(response.getHeaders().getETag())
                    .isEqualTo("\"golden-working-gate-2\"");
                assertThat(response.getHeaders().getCacheControl())
                    .contains("no-store");
                assertThat(response.getBody()).isEqualTo(gate);
            })
            .verifyComplete();
    }
}
