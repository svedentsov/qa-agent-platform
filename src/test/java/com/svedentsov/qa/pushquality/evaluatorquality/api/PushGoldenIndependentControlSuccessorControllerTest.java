package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushGoldenIndependentControlSuccessorControllerTest {
    private static final UUID PROJECT = UUID.fromString("11111111-1111-7111-8111-111111111111");
    private static final UUID PARENT_RUN = UUID.fromString("22222222-2222-7222-8222-222222222222");
    private static final UUID PARENT_CONTROL = UUID.fromString("33333333-3333-7333-8333-333333333333");
    private static final UUID ACTOR = UUID.fromString("44444444-4444-7444-8444-444444444444");
    private static final UUID VERSION = UUID.fromString("55555555-5555-7555-8555-555555555555");
    private static final UUID PUBLICATION = UUID.fromString("66666666-6666-7666-8666-666666666666");
    private static final String FINGERPRINT = "b".repeat(64);

    @Test
    void commandRequiresProjectScopeAndGoldenCuratePermissionAndDoesNotEchoKey() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushGoldenNativeControlService service = mock(PushGoldenNativeControlService.class);
        PushActor identity = new PushActor(ACTOR.toString(), Optional.of("igor"), PushActor.TrustLevel.AUTHENTICATED);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(Mono.empty());
        PushGoldenNativeControlPort.IndependentSuccessor successor = new PushGoldenNativeControlPort.IndependentSuccessor(
            UUID.fromString("77777777-7777-7777-8777-777777777777"), PROJECT,
            UUID.fromString("88888888-8888-7888-8888-888888888888"),
            UUID.fromString("99999999-9999-7999-8999-999999999999"), "QA_EVALUATOR", PARENT_RUN, PARENT_CONTROL,
            UUID.fromString("aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaaa"),
            UUID.fromString("bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbb"),
            UUID.fromString("cccccccc-cccc-7ccc-8ccc-cccccccccccc"), VERSION, PUBLICATION, FINGERPRINT, "GENERATING", false);
        when(service.createIndependentSuccessor(any())).thenReturn(Mono.just(successor));

        var response = new PushGoldenIndependentControlSuccessorController(projects, permissions, service).create(
            PROJECT, PARENT_RUN, "controller-key-0001",
            new PushGoldenIndependentControlSuccessorController.StartIndependentControlSuccessorRequestV1(
                PARENT_CONTROL, VERSION, PUBLICATION, FINGERPRINT)).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().controlId()).isEqualTo(successor.controlId());
        assertThat(response.getBody().idempotentReplay()).isFalse();
        assertThat(response.getHeaders().getLocation().toString()).endsWith(
            "/api/v1/projects/" + PROJECT + "/push-quality/golden-pipeline-runs/" + successor.successorRunId());
        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
        var captured = org.mockito.ArgumentCaptor.forClass(PushGoldenNativeControlService.IndependentSuccessorRequest.class);
        verify(service).createIndependentSuccessor(captured.capture());
        assertThat(captured.getValue().actorUserId()).isEqualTo(ACTOR);
        assertThat(captured.getValue().idempotencyKey()).isEqualTo("controller-key-0001");
    }
}
