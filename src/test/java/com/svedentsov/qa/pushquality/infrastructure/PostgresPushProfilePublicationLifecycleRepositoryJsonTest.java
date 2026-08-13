package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PostgresPushProfilePublicationLifecycleRepositoryJsonTest {

    @Test
    void comparesTypedDecimalsWithEquivalentJsonbNumbers() {
        var repository = new PostgresPushProfilePublicationLifecycleRepository(
            mock(DatabaseClient.class),
            new ObjectMapper().findAndRegisterModules(),
            mock(PushProfilePublicationCompiler.class),
            mock(ReactiveTransactionManager.class)
        );

        var typed = new NumericForm(
            BigDecimal.ZERO,
            new BigDecimal("0.95")
        );
        var stored = Json.of(
            "{\"lowerInclusive\":0,\"minimumCoverage\":0.95}"
        );

        assertThat(repository.sameJson(typed, stored)).isTrue();
        assertThat(repository.sameJson(
            typed,
            Json.of(
                "{\"lowerInclusive\":0," +
                    "\"minimumCoverage\":0.90}"
            )
        )).isFalse();
    }

    private record NumericForm(
        BigDecimal lowerInclusive,
        BigDecimal minimumCoverage
    ) {
    }
}
