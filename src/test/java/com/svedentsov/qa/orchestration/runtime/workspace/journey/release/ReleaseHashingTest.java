package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.ReleaseEvidenceSnapshot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseHashingTest {

    @Test
    void hashesAndStoredJsonDoNotDependOnCallerDateSettings() {
        ObjectMapper numericDates = new ObjectMapper().findAndRegisterModules()
            .enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        ObjectMapper textDates = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        ReleaseHashing first = new ReleaseHashing(numericDates);
        ReleaseHashing second = new ReleaseHashing(textDates);
        ReleaseEvidenceSnapshot snapshot = ReleaseTestFixtures.assessment(
            ReleaseTestFixtures.completePorts()).snapshot();

        assertEquals(first.scopeBindingHash(snapshot.scope()), second.scopeBindingHash(snapshot.scope()));
        assertEquals(first.snapshotHash(snapshot), second.snapshotHash(snapshot));
        assertEquals(first.encode(snapshot), second.encode(snapshot));
        assertTrue(first.encode(snapshot).json().contains("\"asOf\":\"2026-07-11T12:00:00Z\""));
    }
}
