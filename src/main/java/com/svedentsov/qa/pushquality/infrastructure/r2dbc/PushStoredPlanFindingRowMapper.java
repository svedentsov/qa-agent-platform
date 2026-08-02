package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import com.svedentsov.qa.pushquality.application.PushImprovementPlanAssembler.StoredFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.Remediation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationValidationStatus;
import io.r2dbc.spi.Row;

import java.util.Objects;

/** Maps the shared persisted-finding projection for both evaluation engines. */
public final class PushStoredPlanFindingRowMapper {

    private final PushR2dbcRowReaders rows;

    public PushStoredPlanFindingRowMapper(PushR2dbcRowReaders rows) {
        this.rows = Objects.requireNonNull(rows, "rows");
    }

    public StoredPlanFinding map(Row row) {
        PushR2dbcRowReader values = rows.read(row);
        String source = values.requiredText("source", "finding source");
        Severity severity = values.requiredEnum(
                "severity",
                Severity.class,
                "finding severity"
        );
        String ruleCode = values.requiredText(
                "rule_code",
                "finding rule code"
        );
        RemediationStatus status = values.requiredEnum(
                "remediation_status",
                RemediationStatus.class,
                "remediation status"
        );
        RemediationReason reason = values.optionalEnum(
                "remediation_reason_code",
                RemediationReason.class
        );
        RemediationAction action = values.optionalEnum(
                "remediation_action_code",
                RemediationAction.class
        );
        Remediation remediation = new Remediation(
                status,
                reason,
                action,
                values.requiredStringList(
                        "remediation_target_fields",
                        "remediation target fields"
                ),
                values.optionalText("remediation_guidance"),
                values.requiredEnumList(
                        "remediation_constraints_json",
                        RemediationConstraint.class,
                        "remediation constraints"
                ),
                values.booleanOrFalse("requires_external_fact"),
                values.requiredEnum(
                        "remediation_source",
                        RemediationSource.class,
                        "remediation source"
                ),
                values.requiredEnum(
                        "remediation_validation_status",
                        RemediationValidationStatus.class,
                        "remediation validation status"
                ),
                values.requiredText(
                        "remediation_definition_version",
                        "remediation definition version"
                )
        );
        String fallbackActionCode = action == null
                && reason == RemediationReason.CONFLICTING_REMEDIATIONS
                ? ruleCode
                : action == null ? null : action.name();
        return new StoredPlanFinding(
                source,
                new StoredFinding(
                        values.requiredUuid("id"),
                        severity,
                        "DETERMINISTIC".equals(source)
                                && severity == Severity.CRITICAL,
                        fallbackActionCode,
                        remediation
                )
        );
    }

    public record StoredPlanFinding(
            String source,
            StoredFinding finding
    ) {
    }
}
