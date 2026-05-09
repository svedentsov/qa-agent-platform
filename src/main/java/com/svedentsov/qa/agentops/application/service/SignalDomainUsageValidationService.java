package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SignalDomainUsageMatrixResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SignalDomainUsageValidationService {

    public List<SignalDomainUsageMatrixResponse.InconsistencyDto> validate(
            List<SignalDomainUsageMatrixResponse.RowDto> rows,
            List<SignalDomainUsageMatrixResponse.DomainDto> domains
    ) {
        List<SignalDomainUsageMatrixResponse.InconsistencyDto> issues = new ArrayList<>();
        Map<String, SignalDomainUsageMatrixResponse.DomainDto> domainsByCode = domains.stream()
                .collect(Collectors.toMap(SignalDomainUsageMatrixResponse.DomainDto::code, domain -> domain));

        for (SignalDomainUsageMatrixResponse.RowDto row : rows) {
            Map<String, SignalDomainUsageMatrixResponse.CellDto> cells = row.cells().stream()
                    .collect(Collectors.toMap(SignalDomainUsageMatrixResponse.CellDto::domainCode, cell -> cell));
            validateRequiredInheritance(row, cells, domainsByCode, issues);
            validateHardGateNotUsed(row, cells, issues);
            validateParentRequiredChildOptional(row, cells, domainsByCode, issues);
        }
        return issues;
    }

    private void validateRequiredInheritance(
            SignalDomainUsageMatrixResponse.RowDto row,
            Map<String, SignalDomainUsageMatrixResponse.CellDto> cells,
            Map<String, SignalDomainUsageMatrixResponse.DomainDto> domainsByCode,
            List<SignalDomainUsageMatrixResponse.InconsistencyDto> issues
    ) {
        for (SignalDomainUsageMatrixResponse.DomainDto domain : domainsByCode.values()) {
            if (domain.parentDomainCode() == null || domain.parentDomainCode().isBlank()) {
                continue;
            }
            SignalDomainUsageMatrixResponse.CellDto parent = cells.get(domain.parentDomainCode());
            SignalDomainUsageMatrixResponse.CellDto child = cells.get(domain.code());
            if (parent == null || child == null) {
                continue;
            }
            if ("REQUIRED".equals(parent.usageStatus()) && "NOT_USED".equals(child.usageStatus()) && !child.overridden()) {
                issues.add(issue(
                        "REQUIRED_LOST_IN_CHILD_DOMAIN",
                        "warning",
                        domain.code(),
                        row.signalCode(),
                        "Обязательный сигнал отсутствует в дочернем домене без явного переопределения.",
                        "Добавьте причину переопределения или унаследуйте обязательное использование."
                ));
            }
        }
    }

    private void validateHardGateNotUsed(
            SignalDomainUsageMatrixResponse.RowDto row,
            Map<String, SignalDomainUsageMatrixResponse.CellDto> cells,
            List<SignalDomainUsageMatrixResponse.InconsistencyDto> issues
    ) {
        for (SignalDomainUsageMatrixResponse.CellDto cell : cells.values()) {
            if (cell.hardGate() && "NOT_USED".equals(cell.usageStatus())) {
                issues.add(issue(
                        "HARD_GATE_NOT_USED",
                        "critical",
                        cell.domainCode(),
                        row.signalCode(),
                        "Источник жесткого шлюза помечен как неиспользуемый.",
                        "Измените использование на источник жесткого шлюза или удалите связь жесткого шлюза."
                ));
            }
        }
    }

    private void validateParentRequiredChildOptional(
            SignalDomainUsageMatrixResponse.RowDto row,
            Map<String, SignalDomainUsageMatrixResponse.CellDto> cells,
            Map<String, SignalDomainUsageMatrixResponse.DomainDto> domainsByCode,
            List<SignalDomainUsageMatrixResponse.InconsistencyDto> issues
    ) {
        for (SignalDomainUsageMatrixResponse.DomainDto domain : domainsByCode.values()) {
            if (domain.parentDomainCode() == null || domain.parentDomainCode().isBlank()) {
                continue;
            }
            SignalDomainUsageMatrixResponse.CellDto parent = cells.get(domain.parentDomainCode());
            SignalDomainUsageMatrixResponse.CellDto child = cells.get(domain.code());
            if (parent == null || child == null) {
                continue;
            }
            if ("REQUIRED".equals(parent.usageStatus()) && "OPTIONAL".equals(child.usageStatus()) && !child.overridden()) {
                issues.add(issue(
                        "PARENT_REQUIRED_CHILD_OPTIONAL",
                        "warning",
                        domain.code(),
                        row.signalCode(),
                        "Обязательный сигнал родительского домена является опциональным в дочернем домене.",
                        "Унаследуйте обязательное использование или зафиксируйте явную причину переопределения."
                ));
            }
        }
    }

    private SignalDomainUsageMatrixResponse.InconsistencyDto issue(
            String code,
            String severity,
            String domainCode,
            String signalCode,
            String title,
            String recommendation
    ) {
        return SignalDomainUsageMatrixResponse.InconsistencyDto.builder()
                .code(code)
                .severity(severity)
                .domainCode(domainCode)
                .signalCode(signalCode)
                .title(title)
                .recommendation(recommendation)
                .build();
    }

}
