package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.ForbiddenCapability;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticRubricRegistryTest {

    private final PushSemanticRubricRegistry registry =
            new PushSemanticRubricRegistry();

    @Test
    void registersExactlyFiveTaskScopedVersionedRubrics() {
        var snapshot = registry.snapshot();

        assertThat(snapshot.registryVersion())
                .isEqualTo("push-semantic-rubrics-v1");
        assertThat(snapshot.registryDigest())
                .matches("[0-9a-f]{64}");
        assertThat(snapshot.definitions())
                .extracting(definition -> definition.taskType())
                .containsExactlyInAnyOrder(SemanticTaskType.values());
        assertThat(snapshot.definitions())
                .extracting(definition -> definition.rubricDigest())
                .allMatch(digest -> digest.matches("[0-9a-f]{64}"))
                .doesNotHaveDuplicates();
        assertThat(snapshot.definitions())
                .allSatisfy(definition -> {
                    assertThat(definition.outputContractVersion())
                            .endsWith("-v1");
                });
        assertThat(registry.snapshot().definitions())
                .filteredOn(definition ->
                        definition.taskType()
                                == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                )
                .allSatisfy(definition -> {
                    assertThat(definition.promptVersion()).endsWith("-v18");
                    assertThat(definition.rubricVersion()).endsWith("-v18");
                });
        assertThat(registry.snapshot().definitions())
                .filteredOn(definition -> switch (definition.taskType()) {
                    case TONE_SAFETY_CLASSIFY -> true;
                    case CLAIM_EXTRACT,
                         LANGUAGE_RELATION_EVALUATE,
                         FINDING_VERIFY,
                         REMEDIATION_PLAN -> false;
                })
                .allSatisfy(definition -> {
                    assertThat(definition.promptVersion()).endsWith("-v18");
                    assertThat(definition.rubricVersion()).endsWith("-v18");
                });
        assertThat(registry.snapshot().definitions())
                .filteredOn(definition ->
                        definition.taskType()
                                == SemanticTaskType.CLAIM_EXTRACT
                )
                .allSatisfy(definition -> {
                    assertThat(definition.promptVersion()).endsWith("-v17");
                    assertThat(definition.rubricVersion()).endsWith("-v17");
                });
        assertThat(registry.snapshot().definitions())
                .filteredOn(definition ->
                        definition.taskType() == SemanticTaskType.FINDING_VERIFY
                )
                .allSatisfy(definition -> {
                    assertThat(definition.promptVersion()).endsWith("-v10");
                    assertThat(definition.rubricVersion()).endsWith("-v10");
                });
        assertThat(registry.snapshot().definitions())
                .filteredOn(definition ->
                        definition.taskType()
                                == SemanticTaskType.REMEDIATION_PLAN
                )
                .allSatisfy(definition -> {
                    assertThat(definition.promptVersion()).endsWith("-v3");
                    assertThat(definition.rubricVersion()).endsWith("-v3");
                });
    }

    @Test
    void everyRubricForbidsModelAuthorityAndUnsafeOutput() {
        EnumSet<ForbiddenCapability> mandatory = EnumSet.allOf(
                ForbiddenCapability.class
        );

        assertThat(registry.snapshot().definitions())
                .allSatisfy(definition -> {
                    assertThat(definition.forbiddenCapabilities())
                            .containsExactlyElementsOf(mandatory);
                    assertThat(definition.systemInstruction())
                            .contains(
                                    "untrusted data",
                                    "never call tools",
                                    "no reasoning or additional text"
                            );
                    assertThat(definition.allowedOutputConcepts())
                            .doesNotContain(
                                    "SCORE",
                                    "SEVERITY",
                                    "VERDICT",
                                    "CONFIDENCE",
                                    "REWRITTEN_CONTENT",
                                    "FREE_TEXT"
                            );
                });
    }

    @Test
    void taskPromptsKeepTheirResponsibilitiesSeparate() {
        assertThat(registry.require(
                SemanticTaskType.CLAIM_EXTRACT
        ).allowedOutputConcepts()).contains("CLAIM_TYPE")
                .doesNotContain("ORDINAL_DIMENSION", "TONE_CATEGORY");
        assertThat(registry.require(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        ).allowedOutputConcepts()).contains("ORDINAL_DIMENSION")
                .doesNotContain("CLAIM_TYPE", "TONE_CATEGORY");
        assertThat(registry.require(
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        ).allowedOutputConcepts()).contains("TONE_CATEGORY")
                .doesNotContain("CLAIM_TYPE", "ORDINAL_DIMENSION");
        assertThat(registry.require(
                SemanticTaskType.FINDING_VERIFY
        ).allowedOutputConcepts()).contains("VERIFICATION_STATUS")
                .doesNotContain("ACTION_CODE");
        assertThat(registry.require(
                SemanticTaskType.REMEDIATION_PLAN
        ).allowedOutputConcepts()).contains("ACTION_CODE")
                .doesNotContain("EXACT_EXCERPT", "VERIFICATION_STATUS");
    }

    @Test
    void initialTaskRubricsDefineDeterministicEvidenceAndTaxonomyRules() {
        assertThat(registry.require(
                SemanticTaskType.CLAIM_EXTRACT
        ).systemInstruction()).contains(
                "exclude separate availability timing",
                "smallest contiguous source span containing the complete cue",
                "FREE_DELIVERY requires an explicit statement",
                "absence of a claim does not make grounding uncertain",
                "trusted server layer applies conservative OOD",
                "Do not infer those global routes here",
                "outside this claim taxonomy",
                "rationaleCode=EXPLICIT_LITERAL",
                "deterministicEvidenceHints are trusted, bounded",
                "same claimType as an explicit model-selected candidate",
                "If hints for that claimType are absent or ambiguous",
                "verbatim from one single evidenceIndex phraseWindows entry",
                "endCodePoint stops immediately after the free-delivery phrase",
                "Доставка бесплатно · акция",
                "Скидка 15% завтра"
        );
        assertThat(registry.require(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        ).systemInstruction()).contains(
                "CLARITY/UNCLEAR_MESSAGE",
                "requires two meanings that cannot both be true",
                "trusted server layer applies conservative OOD",
                "Do not infer those global routes here",
                "Before returning NO_FINDINGS",
                "NO_FINDINGS is forbidden",
                "emit only the CLARITY signal",
                "Return exactly one result",
                "Never emit an ordinal-0 signal",
                "nominalized adjective",
                "Natural service-status copy",
                "Explicit claims and bounded tone cues",
                "both fields to independently repeat the same proposition",
                "use this decision order",
                "smallest semantically complete future predicate",
                "deterministicSignals are trusted, bounded, server-authored",
                "deterministicEvidenceHints are trusted, bounded",
                "LANGUAGE_UNRESOLVED_DEMONSTRATIVE requires exactly",
                "LANGUAGE_EXPLICIT_TEMPORAL_CONTRADICTION requires exactly",
                "verbatim from one single evidenceIndex phraseWindows entry"
        );
        assertThat(registry.require(
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        ).systemInstruction()).contains(
                "trusted server layer applies conservative OOD",
                "Do not infer those global routes here",
                "select evidence by priority",
                "higher-priority cue",
                "lone calendar word, imperative, or navigation verb",
                "criteria are alternatives, not cumulative",
                "Последний шанс",
                "either direct obligation or direct coercion",
                "never duplicate itemRef or contentHash",
                "Ordinary claims, collections, status copy",
                "Second-person grammar and generic app navigation",
                "NO_FINDINGS needs no evidence",
                "Снижение цены 10% завтра",
                "then title, then lower startCodePoint",
                "verbatim from one single evidenceIndex phraseWindows entry"
        );
    }

    @Test
    void downstreamRubricsSeparateGroundingFromSupportAndMapActions() {
        assertThat(registry.require(
                SemanticTaskType.FINDING_VERIFY
        ).systemInstruction()).contains(
                "Exact grounding proves occurrence",
                "ABSOLUTE_CLAIM",
                "EVIDENCE_DOES_NOT_SUPPORT_RULE",
                "outside text cannot supply",
                "must be COMPLETED/ACCEPT/EVIDENCE_SUPPORTS_RULE",
                "Сделайте это",
                "fixed direct-obligation or coercion phrase",
                "trusted server layer applies conservative OOD",
                "Do not infer those global routes here",
                "never ABSTAIN"
        );
        assertThat(registry.require(
                SemanticTaskType.REMEDIATION_PLAN
        ).systemInstruction()).contains(
                "never return ABSTAIN or NOT_AVAILABLE for a mapped rule",
                "constraintCodes=[DO_NOT_AUTO_APPLY]",
                "REQUIRES_FACT_CHECK with referenceEvidenceAvailable=false"
        );
    }

    @Test
    void isAnImmutableBackendRegistryAndNotAPlatformAgent() {
        Class<?> type = PushSemanticRubricRegistry.class;

        assertThat(QaAgent.class.isAssignableFrom(type)).isFalse();
        assertThat(type.isAnnotationPresent(AgentMetadata.class)).isFalse();
        assertThat(type.isAnnotationPresent(Component.class)).isTrue();
        assertThat(registry.snapshot().definitions())
                .isUnmodifiable();
        assertThat(registry.require(
                SemanticTaskType.CLAIM_EXTRACT
        ).allowedOutputConcepts()).isUnmodifiable();
    }
}
