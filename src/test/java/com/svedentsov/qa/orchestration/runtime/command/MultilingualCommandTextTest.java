package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MultilingualCommandTextTest {

    @Test
    void foldsLatinDiacriticsWithoutBreakingCyrillicLetters() {
        assertThat(MultilingualCommandText.foldForLookup("crítica sécurité título"))
                .isEqualTo("critica securite titulo");
        assertThat(MultilingualCommandText.foldForLookup("Ожидаемый результат"))
                .isEqualTo("ожидаемый результат");
    }

    @Test
    void normalizesEnumTokenAcrossConnectorWordsAndArticles() {
        assertThat(MultilingualCommandText.normalizeEnumToken("à approuvé")).isEqualTo("approuve");
        assertThat(MultilingualCommandText.normalizeEnumToken("a la crítica")).isEqualTo("critica");
        assertThat(MultilingualCommandText.normalizeEnumToken("to the SECURITY!")).isEqualTo("security");
    }

    @Test
    void stripsPoliteSuffixesWithoutChangingPayloadBody() {
        assertThat(MultilingualCommandText.stripTrailingPoliteSuffix("\"Token is valid\" please"))
                .isEqualTo("\"Token is valid\"");
        assertThat(MultilingualCommandText.stripOuterQuotes("«Token is valid»"))
                .isEqualTo("Token is valid");
    }
}
