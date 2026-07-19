package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DefectJourneyCodecTest {

    @Test
    void persistedJsonKeepsTheColumnsUsedByTheDatabaseGuard() throws Exception {
        ObjectMapper mapper = JsonMapper.builder()
            .addModule(new Jdk8Module())
            .addModule(new JavaTimeModule())
            .build();
        var snapshot = DefectJourneyTestFixtures.analyzedSnapshot();

        DefectJourneyCodec.Encoded encoded = new DefectJourneyCodec(mapper).encode(snapshot);
        var json = mapper.readTree(encoded.json());

        assertThat(json.path("journeyId").asText()).isEqualTo(snapshot.journeyId().toString());
        assertThat(json.path("sequence").asLong()).isEqualTo(1L);
        assertThat(json.path("scope").path("tenantId").asText())
            .isEqualTo(snapshot.scope().tenantId());
        assertThat(json.path("originalRun").path("receiptHash").asText())
            .isEqualTo(snapshot.originalRun().receiptHash());
        assertThat(json.path("analysis").path("analysisHash").asText())
            .isEqualTo(snapshot.analysis().analysisHash());
        assertThat(json.path("reproduction").isNull() || json.path("reproduction").isMissingNode())
            .isTrue();
        assertThat(encoded.hash()).isEqualTo(DefectJourneyTestFixtures.sha(encoded.json()));
    }
}
