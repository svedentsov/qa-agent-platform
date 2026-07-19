package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J7ReleaseContextApiDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsReleaseLabelsAndExactlySixSelectedRuns() throws Exception {
        var request = J7ReleaseContextApiDtos.create(mapper.readTree(requestJson("")));

        assertThat(request.releaseId()).isEqualTo("release-42");
        assertThat(request.releaseVersion()).isEqualTo("2.4.0");
        assertThat(request.candidateId()).isEqualTo("rc-3");
        assertThat(request.environment()).isEqualTo("staging");
        assertThat(request.sourceRuns()).containsOnlyKeys(JourneySource.values());
        assertThat(request.sourceRuns().values()).doesNotHaveDuplicates();
    }

    @Test
    void rejectsClientSuppliedRevisionStatusTimeAndEvidence() throws Exception {
        assertThatThrownBy(() -> J7ReleaseContextApiDtos.create(mapper.readTree(
                requestJson(",\"sourceRevision\":\"" + "a".repeat(40)
                        + "\",\"status\":\"SUCCEEDED\",\"asOf\":\"2026-01-01T00:00:00Z\""))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J7_RELEASE_CONTEXT_REQUEST_SHAPE_INVALID");
    }

    @Test
    void rejectsDuplicatedRunEvenWhenAllSixSourceNamesArePresent() throws Exception {
        String duplicated = requestJson("").replace(
                "00000000-0000-0000-0000-000000000006",
                "00000000-0000-0000-0000-000000000005");

        assertThatThrownBy(() -> J7ReleaseContextApiDtos.create(mapper.readTree(duplicated)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J7_RELEASE_CONTEXT_SOURCE_RUNS_DUPLICATED");
    }

    private String requestJson(String extraFields) {
        return """
                {
                  "releaseId":"release-42",
                  "releaseVersion":"2.4.0",
                  "candidateId":"rc-3",
                  "environment":"staging",
                  "sourceRuns":{
                    "J1_REQUIREMENTS":"00000000-0000-0000-0000-000000000001",
                    "J2_REGRESSION":"00000000-0000-0000-0000-000000000002",
                    "J3_DEFECT_RETEST":"00000000-0000-0000-0000-000000000003",
                    "J4_EXPLORATORY_UI":"00000000-0000-0000-0000-000000000004",
                    "J5_SECURITY":"00000000-0000-0000-0000-000000000005",
                    "J6_TEST_DATA":"00000000-0000-0000-0000-000000000006"
                  },
                  "idempotencyKey":"j7-context-42"%s
                }
                """.formatted(extraFields);
    }
}
