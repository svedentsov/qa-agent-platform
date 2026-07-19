package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillDiagnostics;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillExecution;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillOperations;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillQueueStats;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LegacySourceBackfillAdminControllerTest {

    @Mock
    private LegacySourceBackfillOperations operationsService;

    @Mock
    private AgentOpsPermissionService permissionService;

    private LegacySourceBackfillAdminController controller;

    @BeforeEach
    void setUp() {
        controller = new LegacySourceBackfillAdminController(operationsService, permissionService);
    }

    @Test
    void sanitizedStatusIsReadOnlyAndRunsOnlyAfterViewPermissionSucceeds() {
        LegacySourceBackfillDiagnostics diagnostics = diagnostics();
        when(permissionService.require(LegacySourceBackfillAdminController.VIEW_PERMISSION))
                .thenReturn(Mono.empty());
        when(operationsService.status()).thenReturn(Mono.just(diagnostics));

        StepVerifier.create(controller.status())
                .expectNext(diagnostics)
                .verifyComplete();

        InOrder order = inOrder(permissionService, operationsService);
        order.verify(permissionService).require(LegacySourceBackfillAdminController.VIEW_PERMISSION);
        order.verify(operationsService).status();
    }

    @Test
    void deniedStatusNeverTouchesOperationsService() {
        when(permissionService.require(LegacySourceBackfillAdminController.VIEW_PERMISSION))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(controller.status())
                .expectError(AccessDeniedException.class)
                .verify();

        verifyNoInteractions(operationsService);
    }

    @Test
    void manualRunStartsOnlyAfterAdminPermissionSucceeds() {
        LegacySourceBackfillExecution execution = new LegacySourceBackfillExecution(
                LegacySourceBackfillExecution.Outcome.EXECUTED,
                diagnostics()
        );
        when(permissionService.require(LegacySourceBackfillAdminController.ADMIN_PERMISSION))
                .thenReturn(Mono.empty());
        when(operationsService.triggerManual()).thenReturn(Mono.just(execution));

        StepVerifier.create(controller.run())
                .assertNext(result -> assertThat(result).isEqualTo(execution))
                .verifyComplete();

        InOrder order = inOrder(permissionService, operationsService);
        order.verify(permissionService).require(LegacySourceBackfillAdminController.ADMIN_PERMISSION);
        order.verify(operationsService).triggerManual();
    }

    @Test
    void deniedManualRunNeverTouchesOperationsService() {
        when(permissionService.require(LegacySourceBackfillAdminController.ADMIN_PERMISSION))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(controller.run())
                .expectError(AccessDeniedException.class)
                .verify();

        verifyNoInteractions(operationsService);
    }

    private LegacySourceBackfillDiagnostics diagnostics() {
        return new LegacySourceBackfillDiagnostics(
                false,
                true,
                "legacy-file-source-registry-v1",
                100,
                20,
                600,
                null,
                new LegacySourceBackfillQueueStats(0, 0, 0, 0, 0, 0)
        );
    }
}
