package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleMechanism;
import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorCatalogFilterParserTest {

    private final PushEvaluatorCatalogFilterParser parser =
            new PushEvaluatorCatalogFilterParser();

    @Test
    void parsesOnlyAllowlistedTypedFilters() {
        LinkedMultiValueMap<String, String> parameters =
                new LinkedMultiValueMap<>();
        parameters.add("q", " дружелюбный ");
        parameters.add("familyCode", "custom_family");
        parameters.add("mechanism", "semantic");
        parameters.add("referenceRequired", "false");
        parameters.add("limit", "25");
        parameters.add("offset", "5");

        var query = parser.parse(parameters);

        assertThat(query.q()).isEqualTo("дружелюбный");
        assertThat(query.familyCode()).isEqualTo("CUSTOM_FAMILY");
        assertThat(query.mechanism()).isEqualTo(RuleMechanism.SEMANTIC);
        assertThat(query.referenceRequired()).isFalse();
        assertThat(query.limit()).isEqualTo(25);
        assertThat(query.offset()).isEqualTo(5);
    }

    @Test
    void rejectsUnknownDuplicateAndUnboundedParameters() {
        LinkedMultiValueMap<String, String> unknown =
                new LinkedMultiValueMap<>();
        unknown.add("role", "admin");
        assertInvalid(unknown);

        LinkedMultiValueMap<String, String> duplicate =
                new LinkedMultiValueMap<>();
        duplicate.add("mechanism", "SEMANTIC");
        duplicate.add("mechanism", "DETERMINISTIC");
        assertInvalid(duplicate);

        LinkedMultiValueMap<String, String> unbounded =
                new LinkedMultiValueMap<>();
        unbounded.add("limit", "101");
        assertInvalid(unbounded);

        LinkedMultiValueMap<String, String> malformedFamily =
                new LinkedMultiValueMap<>();
        malformedFamily.add("familyCode", "custom-family");
        assertInvalid(malformedFamily);

        LinkedMultiValueMap<String, String> retiredGroup =
                new LinkedMultiValueMap<>();
        retiredGroup.add("profileGroup", "TEXT_COMPOSITION");
        assertInvalid(retiredGroup);
    }

    private void assertInvalid(LinkedMultiValueMap<String, String> values) {
        assertThatThrownBy(() -> parser.parse(values))
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_FILTER_INVALID");
    }
}
