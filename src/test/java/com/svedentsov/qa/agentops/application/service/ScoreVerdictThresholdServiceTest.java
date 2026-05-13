package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ScoreVerdictThresholdServiceTest {

    private ScoreVerdictThresholdService service;

    @BeforeEach
    void setUp() {
        service = new ScoreVerdictThresholdService(
                new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules()),
                BigDecimal.valueOf(80),
                BigDecimal.valueOf(60),
                BigDecimal.valueOf(40)
        );
    }

    @Test
    void shouldResolveLegacyThresholdJsonWithTargetAndExcellentFallbacks() {
        var thresholds = service.resolve(Json.of("{\"pass\":85,\"warn\":65,\"fail\":45}"));

        assertThat(thresholds.passThreshold()).isEqualByComparingTo("85");
        assertThat(thresholds.warnThreshold()).isEqualByComparingTo("65");
        assertThat(thresholds.failThreshold()).isEqualByComparingTo("45");
        assertThat(thresholds.targetThreshold()).isEqualByComparingTo("85");
        assertThat(thresholds.excellentThreshold()).isEqualByComparingTo("85");
    }

    @Test
    void shouldResolveTargetAndExcellentFromNewThresholdJson() {
        var thresholds = service.resolve(Json.of("""
                {"pass":80,"warn":60,"fail":40,"target":90,"excellent":97}
                """));

        assertThat(thresholds.passThreshold()).isEqualByComparingTo("80");
        assertThat(thresholds.targetThreshold()).isEqualByComparingTo("90");
        assertThat(thresholds.excellentThreshold()).isEqualByComparingTo("97");
    }

    @Test
    void shouldReturnDefaultsWhenThresholdJsonCannotBeParsed() {
        var thresholds = service.resolve(Json.of("{invalid"));

        assertThat(thresholds.passThreshold()).isEqualByComparingTo("80");
        assertThat(thresholds.warnThreshold()).isEqualByComparingTo("60");
        assertThat(thresholds.failThreshold()).isEqualByComparingTo("40");
        assertThat(thresholds.targetThreshold()).isEqualByComparingTo("80");
        assertThat(thresholds.excellentThreshold()).isEqualByComparingTo("80");
    }
}
