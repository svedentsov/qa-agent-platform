package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushR2dbcMappingPrimitivesTest {

    private final PushR2dbcJsonCodec json = new PushR2dbcJsonCodec(
            new ObjectMapper().findAndRegisterModules()
    );

    @Test
    void readsNumbersTimeAndJsonWithoutImplicitCoercion() {
        Row row = mock(Row.class);
        UUID id = UUID.randomUUID();
        OffsetDateTime timestamp = OffsetDateTime.parse(
                "2026-08-02T01:02:03.123456Z"
        );
        when(row.get("small_count")).thenReturn(new BigDecimal("42"));
        when(row.get("large_count")).thenReturn(9_000_000_000L);
        when(row.get("score")).thenReturn(new BigDecimal("98.750"));
        when(row.get("occurred_at")).thenReturn(timestamp);
        when(row.get("labels")).thenReturn(Json.of("[\"A\",\"B\"]"));
        when(row.get("id", UUID.class)).thenReturn(id);

        PushR2dbcRowReader values = new PushR2dbcRowReader(row, json);

        assertThat(values.requiredInt("small_count")).isEqualTo(42);
        assertThat(values.requiredLong("large_count"))
                .isEqualTo(9_000_000_000L);
        assertThat(values.requiredDecimal("score"))
                .isEqualByComparingTo("98.750");
        assertThat(values.requiredInstant("occurred_at"))
                .isEqualTo(timestamp.toInstant());
        assertThat(values.requiredStringList("labels", "labels"))
                .containsExactly("A", "B");
        assertThat(values.requiredUuid("id")).isEqualTo(id);
    }

    @Test
    void rejectsFractionalOverflowAndWrongTimestampTypes() {
        Row row = mock(Row.class);
        when(row.get("fractional")).thenReturn(new BigDecimal("1.5"));
        when(row.get("overflow")).thenReturn(
                new BigDecimal("9223372036854775808")
        );
        when(row.get("occurred_at")).thenReturn("2026-08-02T01:02:03Z");
        PushR2dbcRowReader values = new PushR2dbcRowReader(row, json);

        assertThatThrownBy(() -> values.requiredInt("fractional"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("fractional");
        assertThatThrownBy(() -> values.requiredLong("overflow"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("overflow");
        assertThatThrownBy(() -> values.requiredInstant("occurred_at"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("occurred_at");
    }

    @Test
    void typedBinderUsesUtcAndConcreteNullTypes() {
        DatabaseClient.GenericExecuteSpec spec = mock(
                DatabaseClient.GenericExecuteSpec.class
        );
        when(spec.bindNull("text", String.class)).thenReturn(spec);
        when(spec.bindNull("id", UUID.class)).thenReturn(spec);

        assertThat(PushR2dbcBinder.timestamp(Instant.EPOCH))
                .isEqualTo(OffsetDateTime.parse("1970-01-01T00:00:00Z"));
        assertThat(PushR2dbcBinder.nullableText(spec, "text", null))
                .isSameAs(spec);
        assertThat(PushR2dbcBinder.nullableUuid(spec, "id", null))
                .isSameAs(spec);
        verify(spec).bindNull("text", String.class);
        verify(spec).bindNull("id", UUID.class);
    }

    @Test
    void sqlPolicyPreservesBytesAndRejectsIncompleteFences() {
        String liveLease = """
                UPDATE push_evaluation_jobs
                   SET updated_at = clock_timestamp()
                 WHERE lease_token = :leaseToken
                   AND lease_expires_at > clock_timestamp()
                """;
        String databaseClock = "SELECT clock_timestamp() AS database_now";

        assertThat(PushQualitySqlPolicy.liveLeaseStatement(liveLease))
                .isSameAs(liveLease);
        assertThat(PushQualitySqlPolicy.databaseClockStatement(databaseClock))
                .isSameAs(databaseClock);
        assertThatThrownBy(() -> PushQualitySqlPolicy.liveLeaseStatement(
                "SELECT 1 WHERE lease_token = :leaseToken"
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                PushQualitySqlPolicy.databaseClockStatement("SELECT now()"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
