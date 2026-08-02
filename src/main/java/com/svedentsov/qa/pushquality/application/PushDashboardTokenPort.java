package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushMetricContracts
        .SnapshotIdentity;

import java.time.Instant;

/** Application boundary for opaque dashboard snapshot tokens. */
public interface PushDashboardTokenPort {

    String token(SnapshotIdentity identity, Instant expiresAt);

    String hash(String rawToken);

    Instant embeddedExpiry(String rawToken);
}
