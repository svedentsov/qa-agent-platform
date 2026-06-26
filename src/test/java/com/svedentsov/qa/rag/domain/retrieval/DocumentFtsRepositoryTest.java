package com.svedentsov.qa.rag.domain.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentFtsRepositoryTest {

    private final DocumentFtsRepository repository = new DocumentFtsRepository(null, new ObjectMapper());

    @Test
    void normalizesHumanQuestionToSafeTsQuery() {
        String tsQuery = repository.toTsQuery("\"Сценарий CashFlow если клиент выбрал\" что там?");

        assertThat(tsQuery).isEqualTo("Сценарий | CashFlow | если | клиент | выбрал | что | там");
    }
    @Test
    void dropsEnglishQuestionWordsFromFactLookup() {
        String tsQuery = repository.toTsQuery("What SLA and owner does the Gold plan have?");

        assertThat(tsQuery).isEqualTo("SLA | owner | Gold | plan");
    }

    @Test
    void excludesUserFilesWhenOwnerIsMissing() {
        String sql = DocumentFtsAccessFilter.sqlFor(List.of("knowledge_page", "user_file"), null);

        assertThat(sql).contains("metadata ->> 'doc_type' <> 'user_file'");
        assertThat(sql).contains("source_file_id");
        assertThat(DocumentFtsAccessFilter.shouldBindUserFileOwner(List.of("knowledge_page", "user_file"), null)).isFalse();
    }

    @Test
    void allowsOwnerScopedUserFiles() {
        String sql = DocumentFtsAccessFilter.sqlFor(List.of("knowledge_page", "user_file"), "igor");

        assertThat(sql).contains("file_metadata fm");
        assertThat(sql).contains(":userFileOwner");
        assertThat(DocumentFtsAccessFilter.shouldBindUserFileOwner(List.of("knowledge_page", "user_file"), "igor")).isTrue();
    }

    @Test
    void guardsUnscopedSearchAgainstPrivateUserFiles() {
        String sql = DocumentFtsAccessFilter.sqlFor(List.of(), null);

        assertThat(sql).contains("COALESCE(metadata ->> 'doc_type', '') <> 'user_file'");
    }
}
