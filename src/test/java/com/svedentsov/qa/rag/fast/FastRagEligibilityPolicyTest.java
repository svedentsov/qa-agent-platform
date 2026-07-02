package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FastRagEligibilityPolicyTest {

    private final FastRagEligibilityPolicy policy = new FastRagEligibilityPolicy(true, 240, 4);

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
