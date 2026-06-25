package com.svedentsov.qa.rag.domain.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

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
}
