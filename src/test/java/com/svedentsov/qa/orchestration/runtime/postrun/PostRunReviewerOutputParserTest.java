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
    void rejectsUnknownArtifactAndSummaryReferences() {
        assertInvalid(
                validJson().replace("\"trace:0\"", "\"artifact:unknown\""),
                "unknown artifact"
        );
        assertInvalid(
                validJson().replace("\"trace:0\"", "\"summary:unknown\""),
                "unknown summary key"
        );
    }

    @Test
    void rejectsReferencesWhenEvidencePackageIsMissing() {
        assertThatThrownBy(() -> parser.parse(validJson(), null))
                .isInstanceOf(PostRunReviewerOutputException.class)
                .hasMessageContaining("without an evidence package");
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

    @Test
    void rejectsEmptyNonObjectUnknownAndIncompleteRootContracts() {
        for (String raw : new String[]{null, "", " ", "[]", "null", "true"}) {
            assertThatThrownBy(() -> parser.parse(raw, evidence()))
                    .isInstanceOf(PostRunReviewerOutputException.class);
        }
        assertInvalid(validJson().replace("\"outcome\":", "\"unexpected\": true, \"outcome\":"),
                "unsupported field");
        assertInvalid(validJson().replace("\"outcome\": \"CANDIDATES_CREATED\",", ""),
                "outcome is required");
        assertInvalid(validJson().replace("\"CANDIDATES_CREATED\"", "12"),
                "outcome must be a string");
        assertInvalid(validJson().replace("\"CANDIDATES_CREATED\"", "\"UNKNOWN\""),
                "unsupported value");
        assertInvalid("{\"outcome\":\"CANDIDATES_CREATED\",\"decisions\":[]}",
                "requires at least one decision");
        assertInvalid(validJson().replace("\"CANDIDATES_CREATED\"", "\"NO_OP\""),
                "Only CANDIDATES_CREATED");
    }

    @Test
    void rejectsEveryMalformedDecisionContainerAndRequiredField() {
        assertInvalid(validJson().replace("\"decisions\": [", "\"decisions\": null, \"ignored\": ["),
                "unsupported field");
        assertInvalid(validJson().replaceFirst("\\[\\s*\\{", "[1, {"),
                "must be an object");
        assertInvalid(validJson().replace("\"type\":", "\"unexpected\": true, \"type\":"),
                "unsupported field");
        assertInvalid(validJson().replace("\"MEMORY_CANDIDATE\"", "\"NO_OP\""),
                "must not use NO_OP");
        assertInvalid(validJson().replace("\"targetRef\": \"memory:project\",", ""),
                "targetRef/target is required");
        PostRunReviewerOutput alias = parser.parse(
                validJson().replace("\"targetRef\"", "\"target\""), evidence());
        assertThat(alias.decisions().getFirst().targetRef()).isEqualTo("memory:project");
        assertInvalid(validJson().replace("\"summary\": \"Store a durable project preference\"", "\"summary\": null"),
                "summary is required");
        assertInvalid(validJson().replace("\"rationale\": \"The trace contains an explicit memory proposal\"",
                        "\"rationale\": {}"),
                "rationale must be a string");
    }

    @Test
    void rejectsEveryConfidenceListAndObjectShapeViolation() {
        assertInvalid(validJson().replace("\"confidence\": 0.8,", ""), "confidence must be a number");
        assertInvalid(validJson().replace("\"confidence\": 0.8", "\"confidence\": \"high\""),
                "confidence must be a number");
        assertInvalid(validJson().replace("\"confidence\": 0.8", "\"confidence\": -0.1"),
                "between 0 and 1");
        assertInvalid(validJson().replace("\"evidenceRefs\": [\"trace:0\"]", "\"evidenceRefs\": null"),
                "at least one reference");
        assertInvalid(validJson().replace("[\"trace:0\"]", "\"trace:0\""),
                "must be an array");
        assertInvalid(validJson().replace("\"trace:0\"", "1"),
                "non-empty strings");
        assertInvalid(validJson().replace("\"trace:0\"", "\" \""),
                "non-empty strings");
        assertInvalid(validJson().replace("\"evidenceRefs\": [\"trace:0\"]",
                        "\"evidenceRefs\": [\"trace:0\"], \"patch\": [], \"risk\": {}"),
                "patch must be an object");
        assertInvalid(validJson().replace("\"evidenceRefs\": [\"trace:0\"]",
                        "\"evidenceRefs\": [\"trace:0\"], \"tags\": {}"),
                "tags must be an array");
        assertInvalid(validJson().replace("\"evidenceRefs\": [\"trace:0\"]",
                        "\"evidenceRefs\": [\"trace:0\"], \"tags\": [1]"),
                "non-empty strings");
        assertInvalid(validJson().replace("\"decisions\": [", "\"metadata\": [], \"decisions\": ["),
                "metadata must be an object");
    }

    @Test
    void validatesEveryEvidenceReferenceNamespaceAndTraceBoundary() {
        for (String ref : List.of("trace:", "trace:x", "trace:-1", "trace:2")) {
            String expected = ref.equals("trace:x") || ref.equals("trace:") ? "numeric" : "outside";
            assertInvalid(validJson().replace("trace:0", ref), expected);
        }
        assertInvalid(validJson().replace("trace:0", "artifact:"), "unknown artifact");
        assertInvalid(validJson().replace("trace:0", "summary:"), "unknown summary key");
        assertInvalid(validJson().replace("trace:0", "other:value"), "must start with");
    }

    @Test
    void acceptsPolicyRecommendationWhenEnabledAndNullableOptionalFields() {
        properties.setAllowPolicyRecommendations(true);
        PostRunReviewerOutput output = parser.parse(
                validJson()
                        .replace("MEMORY_CANDIDATE", "MODE_POLICY_RECOMMENDATION")
                        .replace("\"evidenceRefs\": [\"trace:0\"]",
                                "\"evidenceRefs\": [\"trace:0\"], \"patch\": null, \"risk\": null, \"tags\": null"),
                evidence());
        assertThat(output.decisions().getFirst().type())
                .isEqualTo(PostRunReviewDecisionType.MODE_POLICY_RECOMMENDATION);
        assertThat(output.decisions().getFirst().patch()).isEmpty();
        assertThat(output.decisions().getFirst().risk()).isEmpty();

        PostRunReviewerOutputParser defaults = new PostRunReviewerOutputParser();
        assertThat(defaults.parse("{\"outcome\":\"NO_OP\",\"decisions\":null}", evidence()).decisions())
                .isEmpty();
        assertThat(new PostRunReviewerOutputParser(null, null)
                .parse("{\"outcome\":\"NO_OP\"}", evidence()).outcome())
                .isEqualTo(PostRunReviewOutcome.NO_OP);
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
                Map.of("signals", List.of("MEMORY_PROPOSED")),
                PostRunEvidenceProvenance.REAL
        );
    }
}
