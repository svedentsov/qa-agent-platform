package com.svedentsov.qa.rag.fast;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FastRagSourceScopeExtractorTest {

    @Test
    void extractsRussianPrepositionalSourceName() {
        assertThat(FastRagSourceScopeExtractor.sourceNames(
                "В источнике \"RAG UI Beta 20260624\" какие API rate limit?"
        )).containsExactly("RAG UI Beta 20260624");
    }

    @Test
    void extractsEnglishSourceName() {
        assertThat(FastRagSourceScopeExtractor.sourceNames(
                "In source \"RAG UI Beta 20260624\", what API rate limit is configured?"
        )).containsExactly("RAG UI Beta 20260624");
    }

    @Test
    void extractsUnquotedFileNameWithoutTreatingFieldIdentifiersAsSources() {
        assertThat(FastRagSourceScopeExtractor.sourceNames(
                "Выведи только UNIQUE_TOKEN из файла agent-mode-file-a-20260718.txt."
        )).containsExactly("agent-mode-file-a-20260718.txt");
        assertThat(FastRagSourceScopeExtractor.sourceNames(
                "Выведи только UNIQUE_TOKEN из выбранного источника."
        )).isEmpty();
    }
}
