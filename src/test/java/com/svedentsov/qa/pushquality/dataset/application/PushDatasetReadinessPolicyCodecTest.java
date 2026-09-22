package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetReadinessPolicyCodecTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final PushDatasetReadinessPolicyCodec codec =
        new PushDatasetReadinessPolicyCodec();

    @Test
    void emptyNewDescriptorPolicyMeansTheOneCurrentV1Default() {
        var policy = codec.decode(
            mapper.createObjectNode(),
            mapper.createObjectNode()
        );

        assertThat(policy.reviewPolicyVersion()).isEqualTo(
            PushDatasetReadinessPolicyCodec.REVIEW_POLICY_VERSION
        );
        assertThat(policy.coveragePolicyVersion()).isEqualTo(
            PushDatasetReadinessPolicyCodec.COVERAGE_POLICY_VERSION
        );
        assertThat(policy.reviewPolicy().dualReview()).isFalse();
        assertThat(policy.reviewPolicy().requiredCoverageSlices()).isEmpty();
        assertThat(policy.reviewPolicy().notApplicableCoverage()).isEmpty();
    }

    @Test
    void rejectsUnknownOrUnsafePolicyFieldsWithoutACompatibilityPath() {
        ObjectNode review = mapper.createObjectNode();
        review.put("unexpected", true);
        ObjectNode coverage = mapper.createObjectNode();
        coverage.putArray("requiredCoverageSlices").add("PASS_SLICE");
        ObjectNode exceptions = coverage.putObject("notApplicableCoverage");
        ObjectNode exception = exceptions.putObject("PASS_SLICE");
        exception.put("reasonCode", "NOT_NEEDED");
        exception.put("acceptedBy", "review-lead");
        exception.put("acceptedAt", Instant.parse("2026-09-23T04:00:00Z").toString());

        assertThatThrownBy(() -> codec.decode(review, coverage))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("PUSH_DATASET_READINESS_POLICY_INVALID");

        ObjectNode invalidCoverage = coverage.deepCopy();
        invalidCoverage.put("version", "UNSUPPORTED");
        assertThatThrownBy(() -> codec.decode(
            mapper.createObjectNode(),
            invalidCoverage
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("PUSH_DATASET_READINESS_POLICY_INVALID");
    }
}
