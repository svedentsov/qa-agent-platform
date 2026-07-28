package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PushCsvSpreadsheetSanitizerTest {

    private final PushCsvSpreadsheetSanitizer sanitizer =
            new PushCsvSpreadsheetSanitizer();

    @Test
    void neutralizesSpreadsheetFormulaPrefixesWithoutDiscardingWhitespace() {
        assertThat(sanitizer.sanitize("=SUM(A1:A2)"))
                .isEqualTo("'=SUM(A1:A2)");
        assertThat(sanitizer.sanitize("  +cmd|' /C calc'!A0"))
                .isEqualTo("'  +cmd|' /C calc'!A0");
        assertThat(sanitizer.sanitize("\t-42"))
                .isEqualTo("'\t-42");
        assertThat(sanitizer.sanitize("\u2003@malicious"))
                .isEqualTo("'\u2003@malicious");
    }

    @Test
    void preservesNullEmptyWhitespaceOnlyAndOrdinaryValues() {
        assertThat(sanitizer.sanitize(null)).isNull();
        assertThat(sanitizer.sanitize("")).isEmpty();
        assertThat(sanitizer.sanitize(" \t\u2003")).isEqualTo(" \t\u2003");
        assertThat(sanitizer.sanitize("plain text")).isEqualTo("plain text");
        assertThat(sanitizer.sanitize("  42")).isEqualTo("  42");
        assertThat(sanitizer.sanitize("'=already escaped"))
                .isEqualTo("'=already escaped");
    }
}
