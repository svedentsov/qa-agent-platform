package com.svedentsov.qa.orchestration.doctor;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentDoctorControllerScopeTest {

    @Test
    void crossProjectRepairCannotBeApplied() {
        AgentDoctorService service = mock(AgentDoctorService.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentDoctorController controller = new AgentDoctorController(service, authorizer);
        UUID repairId = UUID.randomUUID();
        UUID diagnosisId = UUID.randomUUID();
        UUID scanId = UUID.randomUUID();
        AgentRepairProposal repair = new AgentRepairProposal();
        repair.setId(repairId);
        repair.setDiagnosisId(diagnosisId);
        AgentDoctorApiDtos.DiagnosisResponse diagnosis = mock(AgentDoctorApiDtos.DiagnosisResponse.class);
        AgentDoctorApiDtos.ScanDetailResponse detail = mock(AgentDoctorApiDtos.ScanDetailResponse.class);
        AgentDoctorApiDtos.ScanResponse scan = mock(AgentDoctorApiDtos.ScanResponse.class);
        when(diagnosis.scanId()).thenReturn(scanId);
        when(detail.scan()).thenReturn(scan);
        when(scan.projectId()).thenReturn("00000000-0000-0000-0000-000000000002");
        when(service.getRepairForAuthorization(repairId)).thenReturn(Mono.just(repair));
        when(service.diagnosisDetail(diagnosisId)).thenReturn(Mono.just(diagnosis));
        when(service.scanDetail(scanId)).thenReturn(Mono.just(detail));
        when(authorizer.verifyStringScopes(null, scan.projectId(), null))
                .thenReturn(Mono.error(new AccessDeniedException("cross project")));

        StepVerifier.create(controller.applyRepair(
                                repairId,
                                new AgentDoctorApiDtos.DismissDiagnosisRequest("attacker", "apply")
                        )
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                RequestIdentity.authenticated(
                                        "alice", "alice", List.of(), List.of("ORCHESTRATION_ADMIN"), List.of(), List.of()
                                )
                        )))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(service, never()).applyRepair(any(), any(), any());
    }
}
