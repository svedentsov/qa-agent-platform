package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.ReferenceVersionField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleAuthorityStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.SourceClauseStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.EvaluatorPolicySnapshot;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorPolicyRegistryTest {

    private static final String EXPECTED_POLICY_DIGEST =
            "b80093ae7a345ebc0341f2e1b1dfd237"
                    + "63d514beb96ea1e6566e8914632d5e2c";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void loadsExactImmutableRussianRolloutWithoutHardGates() {
        PushEvaluatorPolicyRegistry registry =
                new PushEvaluatorPolicyRegistry(objectMapper);
        EvaluatorPolicySnapshot snapshot = registry.snapshot();

        assertThat(snapshot.policyId()).isEqualTo("push-tone-of-voice-ru");
        assertThat(snapshot.version())
                .isEqualTo("tov-policy-ru-RU-rollout-v1");
        assertThat(snapshot.locale()).isEqualTo("ru-RU");
        assertThat(snapshot.rules()).hasSize(51);
        assertThat(snapshot.rules())
                .extracting(rule -> rule.ruleCode())
                .doesNotHaveDuplicates();
        assertThat(snapshot.rules())
                .noneMatch(rule -> rule.hardGateAuthority());
        assertThat(snapshot.referenceVersions().asMap().keySet())
                .containsExactlyInAnyOrderElementsOf(
                        Set.of(ReferenceVersionField.values())
                );
        assertThatThrownBy(() -> snapshot.rules().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(registry.requireRule("TOV_TITLE_LENGTH").ruleCode())
                .isEqualTo("TOV_TITLE_LENGTH");
        assertThatThrownBy(() -> registry.requireRule("TOV_UNKNOWN"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown evaluator rule");
    }

    @Test
    void pinsStableNormalizedDigest() {
        PushEvaluatorPolicyRegistry registry =
                new PushEvaluatorPolicyRegistry(objectMapper);

        assertThat(registry.normalizedDigest())
                .isEqualTo(EXPECTED_POLICY_DIGEST);
        assertThat(PushEvaluatorPolicyRegistry.calculateNormalizedDigest(
                registry.snapshot()
        )).isEqualTo(EXPECTED_POLICY_DIGEST);
    }

    @Test
    void givesDecisionAuthorityOnlyToMappedPureDeterministicRules() {
        EvaluatorPolicySnapshot snapshot =
                new PushEvaluatorPolicyRegistry(objectMapper).snapshot();

        assertThat(snapshot.rules())
                .filteredOn(rule -> rule.authorityStatus()
                        == RuleAuthorityStatus.DECISION_ELIGIBLE)
                .hasSize(9)
                .allSatisfy(rule -> {
                    assertThat(rule.sourceStatus())
                            .isEqualTo(SourceClauseStatus.RULE_MAPPED);
                    assertThat(rule.sourceClauseIds()).isNotEmpty();
                    assertThat(rule.sourceExamples())
                            .hasSameSizeAs(rule.sourceClauseIds())
                            .allSatisfy(example -> {
                                assertThat(example.positiveRef()).isNotBlank();
                                assertThat(example.negativeRef()).isNotBlank();
                                assertThat(example.exceptionRef()).isNotBlank();
                            });
                    assertThat(rule.maximumPenalty()).isEqualTo(100);
                });
        assertThat(snapshot.rules())
                .filteredOn(rule -> rule.authorityStatus()
                        == RuleAuthorityStatus.ADVISORY_ONLY)
                .hasSize(36)
                .allSatisfy(rule ->
                        assertThat(rule.maximumPenalty()).isZero());
        assertThat(snapshot.rules())
                .filteredOn(rule -> rule.authorityStatus()
                        == RuleAuthorityStatus.DEFERRED)
                .hasSize(6)
                .allSatisfy(rule -> {
                    assertThat(rule.sourceStatus())
                            .isEqualTo(SourceClauseStatus.DEFERRED);
                    assertThat(rule.decisionEligible()).isFalse();
                    assertThat(rule.maximumPenalty()).isZero();
                });
    }

    @Test
    void assignsExactlyOneOwnershipRecordPerRuleAndSourceClause() {
        EvaluatorPolicySnapshot snapshot =
                new PushEvaluatorPolicyRegistry(objectMapper).snapshot();
        Set<String> ownedClauses = new HashSet<>();

        snapshot.rules().forEach(rule -> {
            assertThat(rule.ownership().sourceDecisionOwner()).isNotBlank();
            assertThat(rule.ownership().findingOwner()).isNotBlank();
            assertThat(rule.ownership().penaltyOwner()).isNotBlank();
            assertThat(rule.sourceClauseIds())
                    .allSatisfy(clauseId ->
                            assertThat(ownedClauses.add(clauseId))
                                    .as("single owner for %s", clauseId)
                                    .isTrue());
        });

        assertThat(ownedClauses).hasSize(51);
        assertThat(snapshot.rules())
                .filteredOn(rule -> rule.ruleCode().equals("TOV_PROMO_FOMO"))
                .singleElement()
                .satisfies(rule -> assertThat(
                        rule.ownership().penaltyOwner()
                ).isEqualTo("TONE_SAFETY_CLASSIFY"));
    }

    @Test
    void rejectsHardGateOrDeferredAuthorityEscalation() throws Exception {
        String source = resourceText(
                PushEvaluatorPolicyRegistry.SOURCE_CATALOG_RESOURCE
        );
        String policy = resourceText(
                PushEvaluatorPolicyRegistry.POLICY_RESOURCE
        );
        String hardGate = policy.replaceFirst(
                "\"hardGateAuthority\"\\s*:\\s*false",
                "\"hardGateAuthority\": true"
        );
        String escalatedDeferred = policy.replaceFirst(
                "\"authorityStatus\"\\s*:\\s*\"DEFERRED\"",
                "\"authorityStatus\": \"DECISION_ELIGIBLE\""
        );

        assertThatThrownBy(() -> load(source, hardGate))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot hard gate");
        assertThatThrownBy(() -> load(source, escalatedDeferred))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DEFERRED source");
    }

    @Test
    void rejectsConflictOrSourceGapAsRuleAuthority() throws Exception {
        String source = resourceText(
                PushEvaluatorPolicyRegistry.SOURCE_CATALOG_RESOURCE
        );
        String policy = resourceText(
                PushEvaluatorPolicyRegistry.POLICY_RESOURCE
        );
        String conflictWithRule = source.replace(
                "\"status\":\"CONFLICT\",\"ruleCode\":null",
                "\"status\":\"CONFLICT\","
                        + "\"ruleCode\":\"TOV_CONFLICT_FAKE\""
        );

        assertThat(conflictWithRule).isNotEqualTo(source);
        assertThatThrownBy(() -> load(conflictWithRule, policy))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "conflict/source-gap clause cannot own a ruleCode"
                );
    }

    @Test
    void rejectsMultipleDecisionOwnersForOneRule() throws Exception {
        String source = resourceText(
                PushEvaluatorPolicyRegistry.SOURCE_CATALOG_RESOURCE
        );
        String policy = resourceText(
                PushEvaluatorPolicyRegistry.POLICY_RESOURCE
        );
        String duplicateOwnerAssignment = source.replace(
                "\"ruleCode\":\"TOV_POLITE_YOU\"",
                "\"ruleCode\":\"TOV_TITLE_LENGTH\""
        );

        assertThat(duplicateOwnerAssignment).isNotEqualTo(source);
        assertThatThrownBy(() -> load(duplicateOwnerAssignment, policy))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate decision owners");
    }

    private EvaluatorPolicySnapshot load(
            String source,
            String policy
    ) throws IOException {
        return PushEvaluatorPolicyRegistry.load(
                objectMapper,
                bytes(source),
                bytes(policy)
        );
    }

    private static InputStream bytes(String value) {
        return new ByteArrayInputStream(
                value.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String resourceText(String resource) throws IOException {
        try (InputStream stream = PushEvaluatorPolicyRegistryTest.class
                .getClassLoader()
                .getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IOException("missing test resource " + resource);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
