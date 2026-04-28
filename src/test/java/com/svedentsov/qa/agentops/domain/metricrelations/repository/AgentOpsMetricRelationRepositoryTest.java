package com.svedentsov.qa.agentops.domain.metricrelations.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.r2dbc.repository.Query;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentOpsMetricRelationRepositoryTest {

    @Test
    void filteredQueryShouldSupportRelationInfluenceAndCriticalFilters() throws NoSuchMethodException {
        Query query = AgentOpsMetricRelationRepository.class
                .getMethod("findActiveByFilters", String.class, String.class, Boolean.class)
                .getAnnotation(Query.class);
        String sql = query.value();

        assertTrue(sql.contains(":relationType"));
        assertTrue(sql.contains(":influenceType"));
        assertTrue(sql.contains(":criticalOnly"));
        assertTrue(sql.contains("is_active = TRUE"));
        assertTrue(sql.contains("ORDER BY critical DESC, strength DESC, relation_type ASC"));
    }

    @Test
    void metricCodeLookupShouldJoinMetricDefinitions() throws NoSuchMethodException {
        Query query = AgentOpsMetricRelationRepository.class
                .getMethod("findActiveByMetricCodes", String.class, String.class)
                .getAnnotation(Query.class);
        String sql = query.value();

        assertTrue(sql.contains("JOIN agentops_metric_definitions source_metric"));
        assertTrue(sql.contains("JOIN agentops_metric_definitions target_metric"));
        assertTrue(sql.contains("source_metric.code = :sourceMetricCode"));
        assertTrue(sql.contains("target_metric.code = :targetMetricCode"));
    }
}
