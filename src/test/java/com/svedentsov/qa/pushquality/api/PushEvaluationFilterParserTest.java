package com.svedentsov.qa.pushquality.api;

import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationFilterParserTest {

    private final PushEvaluationFilterParser parser =
            new PushEvaluationFilterParser();

    @Test
    void parsesRepeatedAndCommaSeparatedTypedValues() {
        var values = new LinkedMultiValueMap<String, String>();
        values.put("effectiveVerdict", List.of("review,block", "PASS"));
        values.put("minimumScore", List.of("65"));
        values.put("duplicate", List.of("true"));
        values.put("page", List.of("0"));

        var filter = parser.parse(values, Set.of("page"));

        assertThat(filter.effectiveVerdicts())
                .containsExactly("BLOCK", "PASS", "REVIEW");
        assertThat(filter.minimumScore()).isEqualByComparingTo("65");
        assertThat(filter.duplicates()).isTrue();
    }

    @Test
    void rejectsEmptyUnknownAndUntypedValues() {
        var empty = new LinkedMultiValueMap<String, String>();
        empty.put("severity", List.of(""));
        assertThatThrownBy(() -> parser.parse(empty, Set.of()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("EMPTY_FILTER_VALUE");

        var unknown = new LinkedMultiValueMap<String, String>();
        unknown.put("recipientId", List.of("secret"));
        assertThatThrownBy(() -> parser.parse(unknown, Set.of()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("UNKNOWN_FILTER_PARAMETER");

        var bool = new LinkedMultiValueMap<String, String>();
        bool.put("outlier", List.of("yes"));
        assertThatThrownBy(() -> parser.parse(bool, Set.of()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("INVALID_FILTER_VALUE");
    }

    @Test
    void parsesRowsOnlyEvaluatorAttributionParameterWithoutAddingItToFilter() {
        var values = new LinkedMultiValueMap<String, String>();
        values.put("evaluatorCode", List.of("TOV_BRAND_PROMOTION_GROUNDING"));

        assertThat(parser.optionalEvaluatorCode(values))
                .isEqualTo("TOV_BRAND_PROMOTION_GROUNDING");
        assertThat(parser.parse(values, Set.of("evaluatorCode")).asMap())
                .doesNotContainKey("evaluatorCode");
    }

    @Test
    void rejectsRepeatedOrMalformedRowsOnlyEvaluatorAttributionParameter() {
        var repeated = new LinkedMultiValueMap<String, String>();
        repeated.put("evaluatorCode", List.of("CHECK_ONE", "CHECK_TWO"));
        assertThatThrownBy(() -> parser.optionalEvaluatorCode(repeated))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("MULTIPLE_FILTER_VALUES:evaluatorCode");

        var malformed = new LinkedMultiValueMap<String, String>();
        malformed.put("evaluatorCode", List.of("not-a-code"));
        assertThatThrownBy(() -> parser.optionalEvaluatorCode(malformed))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("INVALID_FILTER_VALUE:evaluatorCode");
    }
}
