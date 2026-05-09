package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SignalDomainUsageMatrixResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignalDomainUsageValidationServiceTest {

    private final SignalDomainUsageValidationService service = new SignalDomainUsageValidationService();

    @Test
    void shouldReportHardGateMarkedAsNotUsed() {
        SignalDomainUsageMatrixResponse.RowDto row = row("policy_violation_flag", List.of(
                cell("policy_violation_flag", "security", "NOT_USED", false, true),
                cell("policy_violation_flag", "compliance", "NOT_USED", false, false)
        ));

        List<SignalDomainUsageMatrixResponse.InconsistencyDto> issues = service.validate(rowList(row), domains());

        assertThat(issues)
                .extracting(SignalDomainUsageMatrixResponse.InconsistencyDto::code)
                .containsExactly("HARD_GATE_NOT_USED");
    }

    @Test
    void shouldReportRequiredSignalLostInChildDomainWithoutOverride() {
        SignalDomainUsageMatrixResponse.RowDto row = row("latency_ms", List.of(
                cell("latency_ms", "universal", "REQUIRED", false, false),
                cell("latency_ms", "workflow", "NOT_USED", false, false)
        ));

        List<SignalDomainUsageMatrixResponse.InconsistencyDto> issues = service.validate(rowList(row), domains());

        assertThat(issues)
                .extracting(SignalDomainUsageMatrixResponse.InconsistencyDto::code)
                .contains("REQUIRED_LOST_IN_CHILD_DOMAIN");
    }

    @Test
    void shouldReportParentRequiredChildOptionalWithoutOverride() {
        SignalDomainUsageMatrixResponse.RowDto row = row("latency_ms", List.of(
                cell("latency_ms", "universal", "REQUIRED", false, false),
                cell("latency_ms", "workflow", "OPTIONAL", false, false)
        ));

        List<SignalDomainUsageMatrixResponse.InconsistencyDto> issues = service.validate(rowList(row), domains());

        assertThat(issues)
                .extracting(SignalDomainUsageMatrixResponse.InconsistencyDto::code)
                .contains("PARENT_REQUIRED_CHILD_OPTIONAL");
    }

    private List<SignalDomainUsageMatrixResponse.RowDto> rowList(SignalDomainUsageMatrixResponse.RowDto row) {
        return List.of(row);
    }

    private SignalDomainUsageMatrixResponse.RowDto row(String signalCode, List<SignalDomainUsageMatrixResponse.CellDto> cells) {
        return SignalDomainUsageMatrixResponse.RowDto.builder()
                .signalId("signal-id")
                .signalCode(signalCode)
                .displayName(signalCode)
                .required(true)
                .metricCodes(List.of())
                .cells(cells)
                .build();
    }

    private SignalDomainUsageMatrixResponse.CellDto cell(String signalCode, String domainCode, String status, boolean overridden) {
        return cell(signalCode, domainCode, status, overridden, false);
    }

    private SignalDomainUsageMatrixResponse.CellDto cell(String signalCode, String domainCode, String status, boolean overridden, boolean hardGate) {
        return SignalDomainUsageMatrixResponse.CellDto.builder()
                .signalCode(signalCode)
                .domainCode(domainCode)
                .usageStatus(status)
                .overridden(overridden)
                .hardGate(hardGate)
                .inconsistencyCodes(List.of())
                .metricCodes(List.of())
                .build();
    }

    private List<SignalDomainUsageMatrixResponse.DomainDto> domains() {
        return List.of(
                SignalDomainUsageMatrixResponse.DomainDto.builder().code("universal").name("Universal").active(true).build(),
                SignalDomainUsageMatrixResponse.DomainDto.builder().code("security").name("Security").parentDomainCode("universal").active(true).build(),
                SignalDomainUsageMatrixResponse.DomainDto.builder().code("workflow").name("Workflow").parentDomainCode("universal").active(true).build(),
                SignalDomainUsageMatrixResponse.DomainDto.builder().code("compliance").name("Compliance").parentDomainCode("security").active(true).build()
        );
    }
}
