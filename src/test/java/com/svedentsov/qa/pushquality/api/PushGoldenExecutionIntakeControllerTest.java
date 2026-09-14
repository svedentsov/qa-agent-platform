package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import static org.mockito.Mockito.*;

class PushGoldenExecutionIntakeControllerTest {
    private final UUID project=UUID.randomUUID(),dataset=UUID.randomUUID(),run=UUID.randomUUID(),attempt=UUID.randomUUID(),version=UUID.randomUUID();
    private final PushGoldenExecutionIntakePreparationService preparation=mock(PushGoldenExecutionIntakePreparationService.class);
    private final PushGoldenExecutionIntakeService intake=mock(PushGoldenExecutionIntakeService.class);
    private WebTestClient client;
    private String profile,diagnostic;
    @BeforeEach void setup() {
        client=WebTestClient.bindToController(new PushGoldenExecutionIntakeController(preparation,intake))
            .webFilter(new PushQualityFailureApiMapper()).build();
        var root="/api/v1/projects/"+project+"/push-evaluators/TEST_RULE";
        var suffix="/"+run+"/attempts/"+attempt+"/members/member/golden-candidates";
        profile=root+"/executions"+suffix; diagnostic=root+"/versions/"+version+"/test-runs"+suffix;
        var source=new PushEvaluatorAttemptExchangeBindingPort.Selection(project,"TEST_RULE",version,run,attempt,"member",UUID.randomUUID(),UUID.randomUUID(),1);
        var value=new PushGoldenExecutionIntakePreparationService.Preparation(dataset,1,source,Instant.now().plusSeconds(60),
            new PushGoldenExecutionSourcePreparation.PreparedSource(new PushGoldenExecutionSourceSelector.PrivateSource("redacted","body",null,null,null,"a".repeat(64)),"b".repeat(64),"c".repeat(64),true));
        when(preparation.profile(project,"TEST_RULE",run,attempt,"member",dataset)).thenReturn(Mono.just(value));
        when(preparation.diagnostic(project,"TEST_RULE",version,run,attempt,"member",dataset)).thenReturn(Mono.just(value));
    }
    @Test void bothPreviewRoutesReturnOnlyAuthorPreviewWithNoStore() {
        for(var path:new String[]{profile,diagnostic}) {
            client.get().uri(path+"/preview?datasetId="+dataset).exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control","no-store").expectBody()
                .jsonPath("$.title").isEqualTo("redacted").jsonPath("$.confirmationDigest").isNotEmpty()
                .jsonPath("$.contentPreparationVersion").isEqualTo(PushGoldenExecutionSourcePreparation.VERSION)
                .jsonPath("$.redactionChanged").doesNotExist()
                .jsonPath("$.source").doesNotExist().jsonPath("$.sourceContentHash").doesNotExist()
                .jsonPath("$.proposedExpectedResult").doesNotExist();
        }
        verify(preparation).diagnostic(project,"TEST_RULE",version,run,attempt,"member",dataset);
    }
    @Test void createUsesPathScopeAndReturnsNoPrivatePayload() {
        var receipt=new PushGoldenExecutionCandidatePort.Receipt(UUID.randomUUID(),project,dataset,"PENDING_REVIEW",1,false);
        when(intake.create(any())).thenReturn(Mono.just(new PushGoldenExecutionIntakeService.Result(receipt,false)));
        client.post().uri(diagnostic).bodyValue(Map.of("datasetId",dataset,"confirmationDigest","a".repeat(64),
            "expectedResult","FAIL","rationale","reason")).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control","no-store").expectBody()
            .jsonPath("$.candidate.status").isEqualTo("PENDING_REVIEW").jsonPath("$.rationale").doesNotExist();
        verify(intake).create(argThat(value->project.equals(value.projectId()) && version.equals(value.evaluatorVersionId())
            && run.equals(value.runId()) && attempt.equals(value.attemptId()) && value.memberId().equals("member")));
    }
    @Test void invalidBodyNeverReachesWriteService() {
        client.post().uri(profile).bodyValue(Map.of("datasetId",dataset,"confirmationDigest","invalid",
            "expectedResult","FAIL","rationale","")).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(intake);
    }
    @Test void changedPreviewAndCreateAreHttpConflicts() {
        when(preparation.profile(project,"TEST_RULE",run,attempt,"member",dataset)).thenReturn(Mono.error(
            new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,"GOLDEN_INTAKE_SOURCE_CHANGED")));
        client.get().uri(profile+"/preview?datasetId="+dataset).exchange().expectStatus().isEqualTo(409);
        when(intake.create(any())).thenReturn(Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.CONFLICT,"GOLDEN_INTAKE_CONFIRMATION_CHANGED")));
        client.post().uri(profile).bodyValue(Map.of("datasetId",dataset,"confirmationDigest","a".repeat(64),
            "expectedResult","FAIL","rationale","reason")).exchange().expectStatus().isEqualTo(409);
    }
}
