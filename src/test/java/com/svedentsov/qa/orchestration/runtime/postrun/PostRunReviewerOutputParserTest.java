package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostRunReviewerOutputParserTest {

    private PostRunReviewProperties properties;
    private PostRunReviewerOutputParser parser;

    @BeforeEach
    void setUp() {
        properties = new PostRunReviewProperties();
        properties.setMaxCandidatesPerReview(2);
        parser = new PostRunReviewerOutputParser(new ObjectMapper().findAndRegisterModules(), properties);
    }

    @Test
    void parsesValidCandidateOutput() {
        PostRunReviewerOutput output = parser.parse("""
                {
                  "outcome": "CANDIDATES_CREATED",
                  "summary": "Review created one candidate",
                  "rationale": "Evidence is sufficient",
                  "reviewerVersion": "v-test",
                  "metadata": {"reviewer": "ai"},
                  "decisions": [
                    {
                      "type": "MEMORY_CANDIDATE",
                      "targetRef": "memory:project",
                      "title": "Remember preference",
                      "summary": "Store a durable project preference",
                      "rationale": "The trace contains an explicit memory proposal",
                      "patch": {"content": "token=SECRET_123"},
                      "risk": {"score": 0.2},
                      "confidence": 0.81,
                      "evidenceRefs": ["trace:0", "artifact:artifact-1", "summary:signals"],
                      "tags": ["post-run"]
                    }
                  ]
                }
                """, evidence());

        assertThat(output.outcome()).isEqualTo(PostRunReviewOutcome.CANDIDATES_CREATED);
        assertThat(output.reviewerVersion()).isEqualTo("v-test");
        assertThat(output.decisions()).hasSize(1);
        assertThat(output.decisions().getFirst().type()).isEqualTo(PostRunReviewDecisionType.MEMORY_CANDIDATE);
        assertThat(output.decisions().getFirst().patch().get("content")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(output.decisions().getFirst().evidenceRefs())
                .containsExactly("trace:0", "artifact:artifact-1", "summary:signals");
    }

    @Test
    void rejectsMalformedJsonFailClosed() {
        assertInvalid("{not-json", "not valid JSON");
    }

    @Test
    void rejectsUnknownDecisionType() {
        assertInvalid(validJson().replace("MEMORY_CANDIDATE", "UNKNOWN"), "unsupported value");
    }

    @Test
    void rejectsMissingEvidenceRefs() {
        assertInvalid(validJson().replace("\"evidenceRefs\": [\"trace:0\"]", "\"tags\": [\"post-run\"]"), "evidenceRefs");
    }

    @Test
    void rejectsConfidenceOutsideRange() {
        assertInvalid(validJson().replace("\"confidence\": 0.8", "\"confidence\": 1.2"), "between 0 and 1");
    }

    @Test
    void enforcesMaxCandidatesPerReview() {
        assertInvalid("""
                {
                  "outcome": "CANDIDATES_CREATED",
                  "decisions": [
                    {
                      "type": "MEMORY_CANDIDATE",
                      "targetRef": "memory:one",
                      "summary": "one",
                      "rationale": "one",
                      "confidence": 0.5,
                      "evidenceRefs": ["trace:0"]
                    },
                    {
                      "type": "SKILL_PATCH_CANDIDATE",
                      "targetRef": "skill:two",
                      "summary": "two",
                      "rationale": "two",
                      "confidence": 0.5,
                      "evidenceRefs": ["trace:0"]
                    },
                    {
                      "type": "TEST_GAP",
                      "targetRef": "trajectory:three",
                      "summary": "three",
                      "rationale": "three",
                      "confidence": 0.5,
                      "evidenceRefs": ["trace:0"]
                    }
                  ]
                }
                """, "more candidates");
    }

    @Test
    void rejectsModePolicyRecommendationWhenDisabled() {
        assertInvalid(validJson().replace("MEMORY_CANDIDATE", "MODE_POLICY_RECOMMENDATION"), "policy recommendations are disabled");
    }

    @Test
    void acceptsNoOpWithEmptyDecisions() {
        PostRunReviewerOutput output = parser.parse("""
                {
                  "outcome": "NO_OP",
                  "summary": "Nothing useful",
                  "rationale": "Insufficient evidence",
                  "decisions": []
                }
                """, evidence());

        assertThat(output.outcome()).isEqualTo(PostRunReviewOutcome.NO_OP);
        assertThat(output.decisions()).isEmpty();
    }

    private void assertInvalid(String json, String expectedMessage) {
        assertThatThrownBy(() -> parser.parse(json, evidence()))
                .isInstanceOf(PostRunReviewerOutputException.class)
                .hasMessageContaining(expectedMessage)
                .extracting(error -> ((PostRunReviewerOutputException) error).failureType())
                .isEqualTo(PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT);
    }

    private String validJson() {
        return """
                {
                  "outcome": "CANDIDATES_CREATED",
                  "decisions": [
                    {
                      "type": "MEMORY_CANDIDATE",
                      "targetRef": "memory:project",
                      "summary": "Store a durable project preference",
                      "rationale": "The trace contains an explicit memory proposal",
                      "confidence": 0.8,
                      "evidenceRefs": ["trace:0"]
                    }
                  ]
                }
                """;
    }

    private PostRunEvidencePackage evidence() {
        return new PostRunEvidencePackage(
                UUID.randomUUID(),
                null,
                "agent_runtime",
                "COMPLETED",
                false,
                "final",
                2,
                "AGENT",
                "TMS_WORKER",
                "mode_fp",
                List.of("memory proposed", "final answer"),
                List.of("artifact-1"),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED),
                Map.of("signals", List.of("MEMORY_PROPOSED"))
        );
    }
}
