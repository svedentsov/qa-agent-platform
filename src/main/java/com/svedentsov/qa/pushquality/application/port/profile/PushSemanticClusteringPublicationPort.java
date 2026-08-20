package com.svedentsov.qa.pushquality.application.port.profile;

import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
    .RuntimeProfile;

import java.util.Optional;

/**
 * Supplies the exact operator-configured clustering lineage to freeze in a
 * newly published profile. Historical profile snapshots never consult it.
 */
@FunctionalInterface
public interface PushSemanticClusteringPublicationPort {

    Optional<RuntimeProfile> configuredProfile();
}
