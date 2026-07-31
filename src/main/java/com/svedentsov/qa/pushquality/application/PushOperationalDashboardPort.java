package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalObservation;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Project-partitioned operational aggregate read boundary.
 */
public interface PushOperationalDashboardPort {

    Mono<OperationalDashboardSnapshot> load(
            UUID projectId,
            Instant from,
            Instant to
    );

    record OperationalDashboardSnapshot(
            String readModelVersion,
            Instant asOf,
            List<OperationalObservation> observations
    ) {

        public OperationalDashboardSnapshot {
            readModelVersion = Objects.requireNonNull(
                    readModelVersion,
                    "readModelVersion"
            );
            if (readModelVersion.isBlank()
                    || readModelVersion.length() > 80) {
                throw new IllegalArgumentException(
                        "readModelVersion is invalid"
                );
            }
            Objects.requireNonNull(asOf, "asOf");
            observations = List.copyOf(
                    observations == null ? List.of() : observations
            );
        }
    }
}
