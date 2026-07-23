package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FastRagEligibilityPolicyTest {

    private final FastRagEligibilityPolicy policy = new FastRagEligibilityPolicy(true, 240, 2048, 4);

    @Test
    void rejectsExplicitMultiHopUseBothRequest() {
        RagQueryRequest request = request("Use both selected files: what approval is required for MET-HOP-031?");

        assertThat(policy.isExplicitSourceEligible(request)).isFalse();
    }

    @Test
    void keepsExplicitFactComparisonEligible() {
        RagQueryRequest request = request("Compare the SLA values across selected files.");

        assertThat(policy.isExplicitSourceEligible(request)).isTrue();
    }

    @Test
    void rejectsUnscopedTokenLookupWithoutExactIdentifier() {
        RagQueryRequest request = unscopedRequest("What pending token is configured?");

        assertThat(policy.isIndexedLookupEligible(request)).isFalse();
        assertThat(policy.decideIndexedLookup(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.REJECTED_UNSCOPED_SECRET_LOOKUP);
        assertThat(policy.decideControlledNoAnswer(request))
                .isEqualTo(new FastRagEligibilityPolicy.Decision(
                        true,
                        FastRagEligibilityPolicy.Route.CONTROLLED_NO_ANSWER,
                        FastRagEligibilityPolicy.Reason.ELIGIBLE_CONTROLLED_PENDING_UNINDEXED_LOOKUP
                ));
        assertThat(policy.isEligible(request)).isTrue();
    }

    @Test
    void keepsStaleSourceLookupEligibleForControlledNoAnswer() {
        RagQueryRequest request = unscopedRequest("What stale source token is configured after source removal?");

        assertThat(policy.isIndexedLookupEligible(request)).isFalse();
        assertThat(policy.decideControlledNoAnswer(request))
                .isEqualTo(new FastRagEligibilityPolicy.Decision(
                        true,
                        FastRagEligibilityPolicy.Route.CONTROLLED_NO_ANSWER,
                        FastRagEligibilityPolicy.Reason.ELIGIBLE_CONTROLLED_STALE_SOURCE_LOOKUP
                ));
    }

    @Test
    void keepsUnscopedPrivateTokenLookupEligibleForAclFiltering() {
        RagQueryRequest request = unscopedRequest("What User B private token is configured?");

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decideIndexedLookup(request))
                .isEqualTo(new FastRagEligibilityPolicy.Decision(
                        true,
                        FastRagEligibilityPolicy.Route.INDEXED_LOOKUP,
                        FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_ACL_FILTERED_LOOKUP
                ));
    }

    @Test
    void keepsUnscopedTokenLookupWithExactIdentifierEligible() {
        RagQueryRequest request = unscopedRequest("What MET-003 token is indexed?");

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_EXACT_IDENTIFIER);
    }

    @Test
    void keepsUnscopedSourceLookupWithExactIdentifierEligible() {
        RagQueryRequest request = unscopedRequest("На каких страницах встречается информация UNSELECTED-065?");

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_EXACT_IDENTIFIER);
    }

    @Test
    void keepsStandaloneFileNameEligibleForIndexedContentLookup() {
        RagQueryRequest request = unscopedRequest(
                "scale-028-очень-длинное-unicode-имя-ёж-über-проверка.txt"
        );

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_EXACT_IDENTIFIER);
    }

    @Test
    void keepsGeneralIndexedFoundedFactQuestionEligible() {
        RagQueryRequest request = unscopedRequest("Корпорация \"Инновационные Технологии\" была основана в 2005 году?");

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_FACT);
    }

    @Test
    void keepsExplicitRussianKnowledgeBaseFactLookupEligible() {
        RagQueryRequest request = unscopedRequest("найди информацию в базе, Корпорация \"Инновационные Технологии\" была основана в 2005 году?");

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_FACT);
    }

    @Test
    void keepsOutputFileLookupWithExactIdentifierEligible() {
        RagQueryRequest request = unscopedRequest("выведи файл RAG_UI_ALPHA_MARKER_20260624");

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_EXACT_IDENTIFIER);
    }

    @Test
    void keepsExactFileContentLookupEligibleWhenUiModelIsSelected() {
        RagQueryRequest request = new RagQueryRequest(
                "ЧТо в файле QA Agent E2E Knowledge Context AGENT_KNOWLEDGE_CONTEXT_OK_1782909289651?",
                UUID.randomUUID(),
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                "gpt-oss:20b"
        );

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_INDEXED_EXACT_IDENTIFIER);
    }

    @Test
    void keepsFileInventoryEligibleWhenRegenerationCarriesInternalFastModelLabel() {
        RagQueryRequest request = new RagQueryRequest(
                "Какие файлы доступны в системе?",
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                List.of(),
                null,
                "fast-extractive"
        );

        assertThat(policy.isIndexedLookupEligible(request)).isTrue();
        assertThat(policy.decide(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.ELIGIBLE_FILE_INVENTORY);
    }

    @Test
    void keepsLongExplicitSourceDraftEligibleWithinExplicitSourceLimit() {
        String query = """
                Use the indexed requirements document attached to this AGENT chat message. Generate exactly three test-case titles for the refund requirements. Include the marker TD5_REFUND_MATRIX_20260708T1783484860033 and mention that the source was indexed.
                """.trim();
        assertThat(query.length()).isGreaterThan(240);

        RagQueryRequest request = request(query);

        assertThat(policy.decideExplicitSource(request))
                .isEqualTo(new FastRagEligibilityPolicy.Decision(
                        true,
                        FastRagEligibilityPolicy.Route.EXPLICIT_SOURCE,
                        FastRagEligibilityPolicy.Reason.ELIGIBLE_EXPLICIT_SOURCE_DRAFT
                ));
    }

    @Test
    void keepsExplicitSourceReturnRulesCommandEligible() {
        RagQueryRequest request = request(
                "Use the raw CSV and raw JSON files attached to this AGENT chat message. Return the refund rules from both sources."
        );

        assertThat(policy.decideExplicitSource(request).eligible()).isTrue();
    }

    @Test
    void explicitSourceCannotBeRejectedByIntentLexicon() {
        RagQueryRequest request = request("Дай информацию по ранее загруженному файлу");

        assertThat(policy.decideExplicitSource(request))
                .isEqualTo(new FastRagEligibilityPolicy.Decision(
                        true,
                        FastRagEligibilityPolicy.Route.EXPLICIT_SOURCE,
                        FastRagEligibilityPolicy.Reason.ELIGIBLE_EXPLICIT_SOURCE
                ));
    }

    @Test
    void stillRejectsLongUnscopedIndexedLookupAtGeneralLimit() {
        String query = "What owner is configured for the indexed payment refund policy? ".repeat(8);

        RagQueryRequest request = unscopedRequest(query);

        assertThat(policy.decideIndexedLookup(request).reason())
                .isEqualTo(FastRagEligibilityPolicy.Reason.REJECTED_QUERY_TOO_LONG);
    }

    private RagQueryRequest request(String query) {
        return new RagQueryRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                List.of(UUID.randomUUID()),
                List.of(),
                null,
                null
        );
    }

    private RagQueryRequest unscopedRequest(String query) {
        return new RagQueryRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null
        );
    }
}
