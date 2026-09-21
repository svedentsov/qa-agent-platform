package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService.ApiVersion.V1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushAuditTransportVersionServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "8a000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "8a000000-0000-0000-0000-000000000002"
    );

    private PushProjectScopeAuthorizer authorizer;
    private PushRunRepositoryPort runs;
    private PushAuditTransportVersionService service;
    private Run run;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        runs = mock(PushRunRepositoryPort.class);
        service = new PushAuditTransportVersionService(authorizer, runs);
        run = mock(Run.class);
        when(run.id()).thenReturn(RUN_ID);
        when(run.projectId()).thenReturn(PROJECT_ID);
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run));
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.empty());
    }

    @Test
    void persistedV3MarkerIsRejectedByTheV1OnlyBoundary() {
        when(runs.findAuditApiVersion(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just("V3"));

        StepVerifier.create(service.requireRun(RUN_ID, V1))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("Stored Push audit API version is invalid"))
                .verify();
    }

    @Test
    void persistedTemporaryTransportMarkerIsRejectedByTheV1OnlyBoundary() {
        when(runs.findAuditApiVersion(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just("V4"));

        StepVerifier.create(service.requireRun(RUN_ID, V1))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("Stored Push audit API version is invalid"))
                .verify();
    }

    @Test
    void missingPersistedTransportMarkerFailsClosed() {
        when(runs.findAuditApiVersion(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.requireRun(RUN_ID, V1))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(PushQualityFailure.class)
                        .hasMessage("PUSH_AUDIT_API_VERSION_UNAVAILABLE"))
                .verify();
    }

    @Test
    void missingRunFailsBeforeProfileOrPayloadLookup() {
        PushRunRepositoryPort emptyRuns = mock(PushRunRepositoryPort.class);
        PushProjectScopeAuthorizer emptyAuthorizer =
                mock(PushProjectScopeAuthorizer.class);
        when(emptyRuns.findById(RUN_ID)).thenReturn(Mono.empty());
        PushAuditTransportVersionService boundary =
                new PushAuditTransportVersionService(
                        emptyAuthorizer,
                        emptyRuns
                );

        StepVerifier.create(boundary.requireRun(RUN_ID, V1))
                .expectError(com.svedentsov.qa.shared.exception
                        .NotFoundException.class)
                .verify();

        verifyNoInteractions(emptyAuthorizer);
    }
}
