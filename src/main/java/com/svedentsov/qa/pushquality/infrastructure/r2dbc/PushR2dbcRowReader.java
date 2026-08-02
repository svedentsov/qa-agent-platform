package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import com.fasterxml.jackson.databind.JsonNode;
import io.r2dbc.spi.Row;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Strict, column-aware reader for Push Quality PostgreSQL projections.
 *
 * <p>Numeric reads reject truncation and overflow. Timestamp reads accept the
 * two representations produced by the supported R2DBC driver and no implicit
 * string conversion is performed.</p>
 */
public final class PushR2dbcRowReader {

    private final Row row;
    private final PushR2dbcJsonCodec json;

    public PushR2dbcRowReader(Row row, PushR2dbcJsonCodec json) {
        this.row = Objects.requireNonNull(row, "row");
        this.json = Objects.requireNonNull(json, "json");
    }

    public int requiredInt(String column) {
        Number value = requiredNumber(column);
        try {
            return decimal(value).intValueExact();
        } catch (ArithmeticException error) {
            throw invalid(column, "integer is out of range", error);
        }
    }

    public long requiredLong(String column) {
        Number value = requiredNumber(column);
        try {
            return decimal(value).longValueExact();
        } catch (ArithmeticException error) {
            throw invalid(column, "long is out of range", error);
        }
    }

    public BigDecimal requiredDecimal(String column) {
        return decimal(requiredNumber(column));
    }

    public Instant requiredInstant(String column) {
        Instant result = nullableInstant(column);
        if (result == null) {
            throw invalid(column, "timestamp is missing", null);
        }
        return result;
    }

    public Instant nullableInstant(String column) {
        Object value = row.get(column);
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw invalid(column, "timestamp has a wrong type", null);
    }

    public String requiredText(String column, String field) {
        String value = optionalText(column);
        if (value == null || value.isBlank()) {
            throw invalid(field, "text is missing", null);
        }
        return value;
    }

    public String optionalText(String column) {
        Object value = row.get(column);
        if (value == null) {
            return null;
        }
        if (value instanceof CharSequence text) {
            return text.toString();
        }
        throw invalid(column, "text has a wrong type", null);
    }

    public UUID requiredUuid(String column) {
        UUID value = row.get(column, UUID.class);
        if (value == null) {
            throw invalid(column, "UUID is missing", null);
        }
        return value;
    }

    public UUID nullableUuid(String column) {
        return row.get(column, UUID.class);
    }

    public boolean booleanOrFalse(String column) {
        return Boolean.TRUE.equals(row.get(column, Boolean.class));
    }

    public JsonNode requiredJson(String column, String field) {
        return json.read(row.get(column), field);
    }

    public List<String> requiredStringList(String column, String field) {
        return json.readStringList(row.get(column), field);
    }

    public <E extends Enum<E>> List<E> requiredEnumList(
            String column,
            Class<E> type,
            String field
    ) {
        return json.readEnumList(row.get(column), type, field);
    }

    public <E extends Enum<E>> E requiredEnum(
            String column,
            Class<E> type,
            String field
    ) {
        return PushR2dbcJsonCodec.enumValue(
                requiredText(column, field),
                type,
                field
        );
    }

    public <E extends Enum<E>> E optionalEnum(
            String column,
            Class<E> type
    ) {
        String value = optionalText(column);
        return value == null
                ? null
                : PushR2dbcJsonCodec.enumValue(
                        value,
                        type,
                        type.getSimpleName()
                );
    }

    private Number requiredNumber(String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number;
        }
        throw invalid(column, "number is missing or has a wrong type", null);
    }

    private static BigDecimal decimal(Number value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long) {
            return BigDecimal.valueOf(value.longValue());
        }
        double decimal = value.doubleValue();
        if (!Double.isFinite(decimal)) {
            throw new IllegalStateException(
                    "Stored Push Quality number is not finite"
            );
        }
        return BigDecimal.valueOf(decimal);
    }

    private static IllegalStateException invalid(
            String column,
            String reason,
            Throwable cause
    ) {
        String message = "Stored Push Quality column " + column + ": "
                + reason;
        return cause == null
                ? new IllegalStateException(message)
                : new IllegalStateException(message, cause);
    }
}
