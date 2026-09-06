package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContractService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.*;

class PushEvaluatorExecutionContractControllerTest {
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID VERSION = UUID.randomUUID();
    private static final UUID PROFILE = UUID.randomUUID();
    private static final String CODE = "TOV_POLITE_YOU";
    private static final String PATH = "/api/v1/projects/" + PROJECT + "/push-evaluators/" + CODE
        + "/versions/" + VERSION + "/execution-contract";
    private final PushEvaluatorExecutionContractService service = mock(PushEvaluatorExecutionContractService.class);
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToController(new PushEvaluatorExecutionContractController(service))
            .webFilter(new PushQualityFailureApiMapper()).build();
    }

    @Test
    void exactReadIsNoStoreAndPartialCannotBeMistakenForApproval() {
        when(service.read(PROJECT, CODE, VERSION, PROFILE, 7)).thenReturn(Mono.just(partial()));
        client.get().uri(PATH + "?profileId=" + PROFILE + "&profileVersion=7").exchange()
            .expectStatus().isOk().expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody().jsonPath("$.status").isEqualTo("PARTIAL")
            .jsonPath("$.kind").isEqualTo("CURRENT_DEPENDENCY_PREVIEW")
            .jsonPath("$.providerCallMade").isEqualTo(false)
            .jsonPath("$.readinessEvidenceCreated").isEqualTo(false)
            .jsonPath("$.dependenciesFingerprint").isEmpty()
            .jsonPath("$.resolvedInference").isEmpty()
            .jsonPath("$.context.profileVersion").isEqualTo(7);
        verify(service).read(PROJECT, CODE, VERSION, PROFILE, 7);
    }

    @Test
    void bothExactProfileCoordinatesAreRequired() {
        client.get().uri(PATH).exchange().expectStatus().isBadRequest();
        client.get().uri(PATH + "?profileId=" + PROFILE).exchange().expectStatus().isBadRequest();
        client.get().uri(PATH + "?profileVersion=7").exchange().expectStatus().isBadRequest();
        client.get().uri(PATH + "?profileId=not-a-uuid&profileVersion=7").exchange().expectStatus().isBadRequest();
        verifyNoInteractions(service);
    }

    @Test
    void deniedProjectReaderAndUnboundVersionRemainDistinctFailures() {
        when(service.read(PROJECT, CODE, VERSION, PROFILE, 7))
            .thenReturn(Mono.error(new AccessDeniedException("denied")));
        client.get().uri(PATH + "?profileId=" + PROFILE + "&profileVersion=7").exchange()
            .expectStatus().isForbidden();
        when(service.read(PROJECT, CODE, VERSION, PROFILE, 7)).thenReturn(Mono.error(
            new PushQualityFailure(PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY, "VERSION_NOT_BOUND")));
        client.get().uri(PATH + "?profileId=" + PROFILE + "&profileVersion=7").exchange()
            .expectStatus().isEqualTo(422);
    }

    private static ExecutionContract partial() {
        return new ExecutionContract("push-evaluator-execution-contract-v1", ContractKind.CURRENT_DEPENDENCY_PREVIEW,
            ResolutionStatus.PARTIAL, PROJECT, CODE, VERSION, 1,
            new ExecutionContext(ContextSource.PROFILE_SNAPSHOT, PROFILE, UUID.randomUUID(), 7, "a".repeat(64),
                null, null, null, null, null, "PROFILE_SNAPSHOT_EXECUTION_LINEAGE_UNAVAILABLE"),
            new SavedConfiguration("b".repeat(64), "c".repeat(64),
                new ModelBinding(ModelBindingMode.PROJECT_DEFAULT, null, "model-binding-v1"),
                ModelConfiguration.DEFAULT, RuntimeConfiguration.DEFAULT_LLM),
            null, null, null, new ModelObservation(ObservationState.UNAVAILABLE, null, null, List.of("CONTEXT_UNAVAILABLE")),
            List.of(), Map.of(), "push-evaluator-configuration-dependencies-v1", null,
            List.of("PROFILE_SNAPSHOT_EXECUTION_LINEAGE_UNAVAILABLE"), Instant.parse("2026-09-06T12:00:00Z"), false, false);
    }
}
