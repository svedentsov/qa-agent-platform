package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentCapabilityCatalogTraceSummaryTest {

    @Test
    void exportsStableCatalogTraceSummaryContract() {
        AgentCapability visible = new AgentCapability(
                "CALL_RAG",
                AgentCapabilityType.RAG,
                "RAG",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of("source", "rag"),
                List.of()
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                7,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-29T10:00:00Z"),
                List.of(visible),
                List.of()
        );

        Map<String, Object> summary = catalog.traceSummary();

        assertThat(summary)
                .containsEntry("generation", 7L)
                .containsEntry("profile", CapabilityProfile.AGENT.name())
                .containsEntry("builtAt", "2026-06-29T10:00:00Z")
                .containsEntry("visibleCapabilities", 1)
                .containsEntry("deferrableCapabilities", 0)
                .containsKey("toolsetFingerprint")
                .containsKey("toolsetSnapshot");
        assertThat(AgentCapabilityCatalogTraceSummary.from(catalog).toMap())
                .isEqualTo(summary);
    }

    @Test
    void redactsCatalogFingerprintAndSnapshotBeforeExportingTraceSummary() {
        String secret = "TOKEN_SECRET_CAPABILITY_CATALOG_20260630";
        AgentCapabilityCatalogTraceSummary summary = new AgentCapabilityCatalogTraceSummary(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T10:00:00Z"),
                1,
                0,
                "fingerprint token=" + secret,
                Map.of("authorization", "Bearer " + secret)
        );

        assertThat(summary.toMap().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }
}
