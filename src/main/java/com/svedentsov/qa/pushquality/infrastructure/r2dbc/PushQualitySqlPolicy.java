package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import java.util.Objects;
import java.util.regex.Pattern;

/** Canonical guards for security- and concurrency-sensitive SQL literals. */
public final class PushQualitySqlPolicy {

    private static final Pattern LEASE_TOKEN = Pattern.compile(
            "(?s)(?:[a-z_]+\\.)?lease_token\\s*=\\s*:leaseToken"
    );
    private static final Pattern LIVE_EXPIRY = Pattern.compile(
            "(?s)(?:[a-z_]+\\.)?lease_expires_at\\s*>\\s*"
                    + "(?:clock_timestamp\\(\\)|db_time\\.renewed_at)"
    );

    private PushQualitySqlPolicy() {
    }

    public static String liveLeaseStatement(String sql) {
        String statement = Objects.requireNonNull(sql, "sql");
        if (!LEASE_TOKEN.matcher(statement).find()
                || !LIVE_EXPIRY.matcher(statement).find()) {
            throw new IllegalArgumentException(
                    "Push Quality live-lease SQL must use the canonical "
                            + "token and database-clock expiry fence"
            );
        }
        return statement;
    }

    public static String databaseClockStatement(String sql) {
        String statement = Objects.requireNonNull(sql, "sql");
        if (!statement.contains("clock_timestamp()")) {
            throw new IllegalArgumentException(
                    "Push Quality database-clock SQL must use "
                            + "clock_timestamp()"
            );
        }
        return statement;
    }
}
