package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SourceRequest;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SecuritySourceVerifierTest {

    private final SecuritySourceVerifier verifier = new SecuritySourceVerifier();

    @Test
    void acceptsOnlyTheRequestedOpenApiAndCodeVersions() {
        var bundle = SecurityJourneyTestFixtures.sources();

        assertEquals(bundle, verifier.verify(SecurityJourneyTestFixtures.sourceRequest(), bundle));
    }

    @Test
    void rejectsAQuietOpenApiVersionSubstitution() {
        SourceRequest expected = SecurityJourneyTestFixtures.sourceRequest();
        SourceRequest wrongVersion = new SourceRequest(
            expected.scope(), expected.specificationId(), "2026.07.12",
            expected.expectedOpenApiDocumentHash(), expected.repositoryId(),
            expected.expectedCommitHash(), expected.expectedTreeHash(), expected.requestedAt()
        );

        IllegalArgumentException error = assertThrows(
            IllegalArgumentException.class,
            () -> verifier.verify(wrongVersion, SecurityJourneyTestFixtures.sources())
        );

        assertEquals("SECURITY_SOURCE_VERSION_MISMATCH", error.getMessage());
    }
}
