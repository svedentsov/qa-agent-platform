package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalDomainUsageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.request.SignalDomainUsageUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalDomainUsageMatrixResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalDomainUsageMatrixService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalDomainUsageMatrixControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private SignalDomainUsageMatrixService matrixService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(
                new SignalDomainUsageMatrixController(matrixService, permissionService)
        ).build();
    }

    @Test
    void shouldReturnSignalDomainUsageMatrix() {
        when(matrixService.getMatrix(any(SignalDomainUsageMatrixQuery.class))).thenReturn(Mono.just(response()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/signal-domain-usage-matrix")
                        .queryParam("query", "policy")
                        .queryParam("domain", "security")
                        .queryParam("differencesOnly", true)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.summary.totalSignals").isEqualTo(1)
                .jsonPath("$.domains[0].code").isEqualTo("security");

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(matrixService).getMatrix(argThat(query ->
                "policy".equals(query.query())
                        && "security".equals(query.domain())
                        && Boolean.TRUE.equals(query.differencesOnly())
        ));
    }

    @Test
    void shouldUpdateSignalDomainUsageCell() {
        when(matrixService.updateCell(any(SignalDomainUsageUpdateRequest.class))).thenReturn(Mono.just(cell()));

        webTestClient.put()
                .uri("/api/v1/agentops/signal-domain-usage-matrix/cells")
                .bodyValue(SignalDomainUsageUpdateRequest.builder()
                        .signalCode("policy_violation_flag")
                        .domainCode("security")
                        .usageStatus("HARD_GATE_SOURCE")
                        .changedBy("tester")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.signalCode").isEqualTo("policy_violation_flag")
                .jsonPath("$.usageStatus").isEqualTo("HARD_GATE_SOURCE");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    private SignalDomainUsageMatrixResponse response() {
        return SignalDomainUsageMatrixResponse.builder()
                .summary(SignalDomainUsageMatrixResponse.SummaryDto.builder().totalSignals(1).totalDomains(1).build())
                .domains(List.of(SignalDomainUsageMatrixResponse.DomainDto.builder().code("security").name("Security").active(true).build()))
                .rows(List.of())
                .build();
    }

    private SignalDomainUsageMatrixResponse.CellDto cell() {
        return SignalDomainUsageMatrixResponse.CellDto.builder()
                .signalCode("policy_violation_flag")
                .domainCode("security")
                .usageStatus("HARD_GATE_SOURCE")
                .metricCodes(List.of())
                .inconsistencyCodes(List.of())
                .build();
    }
}
