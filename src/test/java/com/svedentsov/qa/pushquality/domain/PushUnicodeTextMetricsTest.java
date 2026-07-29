package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PushUnicodeTextMetricsTest {

    @Test
    void countsExtendedGraphemesCodePointsAndUtf8BytesSeparately() {
        var family = PushUnicodeTextMetrics.measure("👨‍👩‍👧‍👦");
        assertThat(family.graphemes()).isEqualTo(1);
        assertThat(family.codePoints()).isEqualTo(7);
        assertThat(family.utf8Bytes()).isEqualTo(25);

        var decomposed = PushUnicodeTextMetrics.measure("e\u0301");
        assertThat(decomposed.graphemes()).isEqualTo(1);
        assertThat(decomposed.codePoints()).isEqualTo(2);
        assertThat(decomposed.utf8Bytes()).isEqualTo(3);
    }
}
