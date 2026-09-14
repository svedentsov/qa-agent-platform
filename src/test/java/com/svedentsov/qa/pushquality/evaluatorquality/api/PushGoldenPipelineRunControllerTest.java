package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenPipelineRunPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenPipelineRunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenPipelineRunControllerTest {

    private static final UUID PROJECT = UUID.fromString(
        "81500000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "81500000-0000-4000-8000-000000000002"
    );
    private static final UUID RUN = UUID.fromString(
        "81500000-0000-4000-8000-000000000003"
    );
    private static final UUID DATASET = UUID.fromString(
        "81500000-0000-4000-8000-000000000004"
    );
    private static final UUID TOKEN = UUID.fromString(
        "81500000-0000-4000-8000-000000000005"
    );
    private static final String CONFIGURATION = "a".repeat(64);
    private static final String WORKER = "ai-golden:fixture";
    private static final Instant STARTED = Instant.parse(
        "2026-09-11T20:00:00Z"
    );

    private final PushGoldenPipelineRunService service = mock(
        PushGoldenPipelineRunService.class
    );
    private WebTestClient client;

    private final com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionService admission=
        mock(com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionService.class);
    @BeforeEach void setUp() {
        client=WebTestClient.bindToController(new PushGoldenPipelineRunController(service,admission))
            .controllerAdvice(new PushQualityFailureApiMapper()).build();
    }

    @Test void queuesNativeRunWithoutOwnershipCredentials() {
        var initial=run(1,false,"REGISTRY",0,60);
        when(admission.start(PROJECT,PROGRAM,"pipeline-idempotency-key")).thenReturn(Mono.just(initial));
        when(service.find(PROJECT,RUN)).thenReturn(Mono.just(initial));
        client.post().uri(path()).header("Idempotency-Key","pipeline-idempotency-key")
            .contentType(MediaType.APPLICATION_JSON).bodyValue(java.util.Map.of("programId",PROGRAM)).exchange()
            .expectStatus().isAccepted().expectHeader().valueEquals("Location",path()+"/"+RUN)
            .expectBody().jsonPath("$.id").isEqualTo(RUN.toString()).jsonPath("$.fencingToken").doesNotExist()
            .jsonPath("$.run").doesNotExist();
        client.get().uri(path()+"/"+RUN).exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.revision").isEqualTo(1).jsonPath("$.fencingToken").doesNotExist();
        verify(admission).start(PROJECT,PROGRAM,"pipeline-idempotency-key");
    }

    @Test void oldWorkerFieldsAndHeartbeatAreRemovedNotAliased() {
        client.post().uri(path()).header("Idempotency-Key","pipeline-idempotency-key")
            .contentType(MediaType.APPLICATION_JSON).bodyValue(java.util.Map.of("programId",PROGRAM,"workerId",WORKER,
                "configurationFingerprint",CONFIGURATION)).exchange().expectStatus().isBadRequest();
        client.post().uri(path()+"/"+RUN+"/heartbeat").contentType(MediaType.APPLICATION_JSON)
            .bodyValue(java.util.Map.of("stage","COMPLETE")).exchange().expectStatus().isNotFound();
        verifyNoInteractions(admission,service);
    }

    @Test void exposesTerminalHistoryWithoutOperatorFencingToken() {
        when(service.history(PROJECT,PROGRAM,25)).thenReturn(Flux.just(terminalRun()));
        client.get().uri(path()+"/history?programId="+PROGRAM).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control","no-store").expectBody()
            .jsonPath("$.runs[0].status").isEqualTo("COMPLETED_WITH_REJECTIONS")
            .jsonPath("$.runs[0].fencingToken").doesNotExist();
    }

    private static String path() {
        return "/api/v1/projects/" + PROJECT
            + "/push-quality/golden-pipeline-runs";
    }

    private static PushGoldenPipelineRunPort.Run run(
        long revision,
        boolean replay,
        String stage,
        int completed,
        int required
    ) {
        var dataset = new PushGoldenPipelineRunPort.DatasetProgress(
            DATASET, "TOV_LETTER_YO", stage,
            "REGISTRY".equals(stage) ? 0 : 6,
            "REGISTRY".equals(stage) ? "PENDING" : "RUNNING",
            0, 1, null, revision, STARTED.plusSeconds(revision)
        );
        return new PushGoldenPipelineRunPort.Run(
            RUN, PROJECT, PROGRAM, CONFIGURATION, stage,
            "REGISTRY".equals(stage) ? 0 : 6,
            "RUNNING", completed, required,
            "REGISTRY".equals(stage) ? 0 : 36_000,
            "REGISTRY".equals(stage) ? 0 : 360,
            "REGISTRY".equals(stage) ? null : "TOV_LETTER_YO",
            null, WORKER, TOKEN, 7,
            STARTED.plusSeconds(1_200 + revision),
            STARTED.plusSeconds(revision), revision,
            STARTED, STARTED.plusSeconds(revision), null,
            List.of(dataset), replay
        );
    }

    private static PushGoldenPipelineRunPort.Run terminalRun() {
        Instant completedAt = STARTED.plusSeconds(7_200);
        var dataset = new PushGoldenPipelineRunPort.DatasetProgress(
            DATASET, "TOV_LETTER_YO", "COMPLETE", 12, "COMPLETED",
            1, 1, null, 9, completedAt
        );
        return new PushGoldenPipelineRunPort.Run(
            RUN, PROJECT, PROGRAM, CONFIGURATION, "COMPLETE", 12,
            "COMPLETED_WITH_REJECTIONS", 59, 60, 36_000, 1_800,
            null, null, WORKER, TOKEN, 7, completedAt, completedAt,
            9, STARTED, completedAt, completedAt, List.of(dataset), false
        );
    }
}
