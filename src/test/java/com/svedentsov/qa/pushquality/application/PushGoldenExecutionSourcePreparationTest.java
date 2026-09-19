package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PushGoldenExecutionSourcePreparationTest {
    private final PushGoldenExecutionSourcePreparation preparation = new PushGoldenExecutionSourcePreparation();

    @Test void preservesExactSyntheticSensitiveContentWithoutAnyPrivacyPolicy() {
        var input = source(" a@example.test +1-202-555-0147 192.0.2.1 ",
            "password=synthetic-value\n", "token=synthetic-campaign", "a".repeat(64));
        var result = preparation.prepare(input);
        assertThat(result.content()).isSameAs(input);
        assertThat(result.changed()).isFalse();
        assertThat(result.toString()).doesNotContain("example.test", "synthetic-value");
        assertThat(result.contentDigest()).matches("[a-f0-9]{64}");
        assertThat(preparation.prepare(source(input.title(), input.body(), input.campaignContext(), "b".repeat(64)))
            .contentDigest()).isEqualTo(result.contentDigest());
    }

    @Test void exactIdentityDistinguishesUnicodeWhitespaceAndAbsentContext() {
        var original = preparation.prepare(source("é", "Body", null, "a".repeat(64)));
        for (var different : java.util.List.of(source("e\u0301", "Body", null, "a".repeat(64)),
            source("é ", "Body", null, "a".repeat(64)), source("é", "Body", "", "a".repeat(64)))) {
            assertThat(preparation.prepare(different).contentDigest()).isNotEqualTo(original.contentDigest());
        }
        assertThat(original.content().campaignContext()).isNull();
        assertThat(preparation.prepare(original.content()).contentDigest()).isEqualTo(original.contentDigest());
    }

    private PushGoldenExecutionSourceSelector.PrivateSource source(String title, String body, String context, String hash) {
        return new PushGoldenExecutionSourceSelector.PrivateSource(title, body, context,
            "secret=synthetic-insight", "e\u0301\r\n", hash);
    }
}
