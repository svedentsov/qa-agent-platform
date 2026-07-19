package com.svedentsov.qa.orchestration.runtime.source.tool;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class SourceToolContentRepositoryTest {

    @Test
    void utf8BoundNeverSplitsCodePointsOrExceedsByteAndCharacterBudgets() {
        String value = "A😀Б-C";

        String byBytes = SourceToolContentRepository.truncateUtf8(value, 5, 10);
        String byCharacters = SourceToolContentRepository.truncateUtf8(value, 100, 2);

        assertThat(byBytes).isEqualTo("A😀");
        assertThat(byBytes.getBytes(StandardCharsets.UTF_8)).hasSize(5);
        assertThat(byCharacters).isEqualTo("A😀");
        assertThat(byCharacters.codePointCount(0, byCharacters.length())).isEqualTo(2);
    }
}
