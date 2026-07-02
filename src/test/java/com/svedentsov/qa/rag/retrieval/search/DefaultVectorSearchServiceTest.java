package com.svedentsov.qa.rag.retrieval.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultVectorSearchServiceTest {

    private final DefaultVectorSearchService service = new DefaultVectorSearchService(
            null,
            null,
            null,
            new ObjectMapper()
    );

    @Test
    void buildsJsonbRoleMembershipPredicateWithoutAnyArrayBinding() {
        Map<String, Object> params = new HashMap<>();
        Filter.Expression expression = new Filter.Expression(
                Filter.ExpressionType.IN,
                new Filter.Key("allowed_roles"),
                new Filter.Value(List.of("ROLE_USER", "ROLE_QA"))
        );

        String sql = service.buildSecureCriteria(expression, params);

        assertThat(sql).isEqualTo("(jsonb_exists(metadata -> 'allowed_roles', :p0) OR jsonb_exists(metadata -> 'allowed_roles', :p1))");
        assertThat(sql).doesNotContain("ANY(");
        assertThat(params).containsEntry("p0", "ROLE_USER").containsEntry("p1", "ROLE_QA");
    }

    @Test
    void comparesJsonbTextValuesAsStrings() {
        Map<String, Object> params = new HashMap<>();
        Filter.Expression expression = new Filter.Expression(
                Filter.ExpressionType.EQ,
                new Filter.Key("is_public"),
                new Filter.Value(true)
        );

        String sql = service.buildSecureCriteria(expression, params);

        assertThat(sql).isEqualTo("metadata ->> 'is_public' = :p0");
        assertThat(params).containsEntry("p0", "true");
    }

    @Test
    void readsR2dbcJsonMetadataAsString() {
        String metadata = service.metadataJson(Json.of("{\"doc_type\":\"agent_session_memory\"}"));

        assertThat(metadata).isEqualTo("{\"doc_type\":\"agent_session_memory\"}");
    }
}
