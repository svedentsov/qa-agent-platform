package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushStoredPlanFindingRowMapperTest {

    private final PushR2dbcJsonCodec json = new PushR2dbcJsonCodec(
            new ObjectMapper().findAndRegisterModules()
    );
    private final PushStoredPlanFindingRowMapper mapper =
            new PushStoredPlanFindingRowMapper(
                    new PushR2dbcRowReaders(json)
            );

    @Test
    void mapsTheSharedFindingProjectionForBothPersistenceEngines() {
        UUID findingId = UUID.randomUUID();
        Row row = row(findingId, Json.of("[\"RESPECT_PROVIDER_LIMIT\"]"));

        var result = mapper.map(row);

        assertThat(result.source()).isEqualTo("DETERMINISTIC");
        assertThat(result.finding().findingId()).isEqualTo(findingId);
        assertThat(result.finding().severity()).isEqualTo(Severity.CRITICAL);
        assertThat(result.finding().hardGate()).isTrue();
        assertThat(result.finding().fallbackActionCode())
                .isEqualTo(RemediationAction.SHORTEN_TO_PROVIDER_LIMIT.name());
        assertThat(result.finding().remediation().status())
                .isEqualTo(RemediationStatus.AVAILABLE);
        assertThat(result.finding().remediation().targetFields())
                .containsExactly("title");
        assertThat(result.finding().remediation().constraints())
                .containsExactly(RemediationConstraint.RESPECT_PROVIDER_LIMIT);
    }

    @Test
    void rejectsInvalidPersistedEnumArraysAtTheMapperBoundary() {
        Row row = row(UUID.randomUUID(), Json.of("[\"UNKNOWN\"]"));

        assertThatThrownBy(() -> mapper.map(row))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("remediation constraints");
    }

    private static Row row(UUID findingId, Json constraints) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("source", "DETERMINISTIC");
        values.put("severity", "CRITICAL");
        values.put("rule_code", "TITLE_TOO_LONG");
        values.put("remediation_status", "AVAILABLE");
        values.put("remediation_reason_code", null);
        values.put(
                "remediation_action_code",
                "SHORTEN_TO_PROVIDER_LIMIT"
        );
        values.put("remediation_target_fields", Json.of("[\"title\"]"));
        values.put("remediation_guidance", "Shorten the title");
        values.put("remediation_constraints_json", constraints);
        values.put("remediation_source", "RULE_TEMPLATE");
        values.put("remediation_validation_status", "VALIDATED");
        values.put(
                "remediation_definition_version",
                "push-remediation-v1"
        );
        Row row = mock(Row.class);
        when(row.get(anyString())).thenAnswer(invocation ->
                values.get(invocation.getArgument(0, String.class)));
        when(row.get("id", UUID.class)).thenReturn(findingId);
        when(row.get("requires_external_fact", Boolean.class))
                .thenReturn(false);
        return row;
    }
}
