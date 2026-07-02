package com.svedentsov.qa.rag.domain.model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueryFormationStepTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsResultDeeplyAndExposesImmutableJsonLikeResult() {
        List<Object> terms = new ArrayList<>(List.of("release"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("terms", terms);

        QueryFormationStep step = new QueryFormationStep("parse", "Разбор запроса", result);
        terms.add("late");
        result.put("late", true);

        Map<String, Object> exported = (Map<String, Object>) step.result();
        assertThat(exported).containsOnlyKeys("terms");
        assertThat((List<Object>) exported.get("terms")).containsExactly("release");
        assertThatThrownBy(() -> exported.put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<Object>) exported.get("terms")).add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
