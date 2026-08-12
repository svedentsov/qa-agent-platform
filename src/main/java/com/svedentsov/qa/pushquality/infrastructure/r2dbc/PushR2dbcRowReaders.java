package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import io.r2dbc.spi.Row;

import java.util.Objects;

/**
 * Factory that binds the shared JSON codec to individual R2DBC rows.
 */
public final class PushR2dbcRowReaders {

    private final PushR2dbcJsonCodec json;

    public PushR2dbcRowReaders(PushR2dbcJsonCodec json) {
        this.json = Objects.requireNonNull(json, "json");
    }

    public PushR2dbcRowReader read(Row row) {
        return new PushR2dbcRowReader(row, json);
    }
}
