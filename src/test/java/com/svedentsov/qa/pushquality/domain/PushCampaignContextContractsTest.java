package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushCampaignContextContractsTest {

    @Test
    void validatesAndCanonicalizesTypedContextWithRequiredSections() {
        String canonical = PushCampaignContextContracts.canonicalize(
            PushCampaignContextContracts.CURRENT_VERSION,
            List.of(
                "/audience/segments",
                "/delivery/minimumMinutes",
                "/facts",
                "/location/type",
                "/positioning/storefrontCount"
            ),
            """
                {
                  "facts": [{
                    "sourceRef": "campaign-facts:v3",
                    "status": "CONFIRMED",
                    "statement": "Матч состоится 20 августа",
                    "factId": "match-date"
                  }],
                  "schemaVersion": "push-campaign-context-v2",
                  "location": {
                    "sourceRef": "locations:v2",
                    "type": "DARKSTORE"
                  },
                  "delivery": {
                    "sourceRef": "delivery-policy:v4",
                    "minimumMinutes": 15
                  },
                  "positioning": {
                    "sourceRef": "positioning-policy:v2",
                    "storefrontCount": 2
                  },
                  "audience": {
                    "sourceRef": "audience:v7",
                    "segments": ["ALL_USERS"]
                  }
                }
                """
        );

        assertThat(canonical)
            .contains("\"schemaVersion\":\"push-campaign-context-v2\"")
            .contains("\"minimumMinutes\":15")
            .contains("\"storefrontCount\":2")
            .doesNotContain("\n");
    }

    @Test
    void rejectsInvalidPositioningCapability() {
        assertThatThrownBy(() ->
            PushCampaignContextContracts.canonicalize(
                PushCampaignContextContracts.CURRENT_VERSION,
                List.of("/positioning/storefrontCount"),
                "{\"schemaVersion\":\"push-campaign-context-v2\","
                    + "\"positioning\":{\"storefrontCount\":-1,"
                    + "\"sourceRef\":\"positioning:v2\"}}"
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("storefrontCount");
    }

    @Test
    void rejectsMissingRequiredPointerWithoutConvertingItToZero() {
        String context = """
            {
              "schemaVersion": "push-campaign-context-v2",
              "audience": {
                "segments": ["ALL_USERS"],
                "sourceRef": "audience:v7"
              }
            }
            """;

        assertThat(PushCampaignContextContracts.valid(
            PushCampaignContextContracts.CURRENT_VERSION,
            List.of("/delivery/minimumMinutes"),
            context
        )).isFalse();
        assertThatThrownBy(() ->
            PushCampaignContextContracts.canonicalize(
                PushCampaignContextContracts.CURRENT_VERSION,
                List.of("/delivery/minimumMinutes"),
                context
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("/delivery/minimumMinutes");
    }

    @Test
    void rejectsUnknownFieldsDuplicateIdsAndUnversionedPayloads() {
        assertThatThrownBy(() ->
            PushCampaignContextContracts.canonicalize(
                PushCampaignContextContracts.CURRENT_VERSION,
                List.of(),
                "{\"schemaVersion\":\"push-campaign-context-v2\","
                    + "\"secret\":true}"
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("unknown field");

        assertThatThrownBy(() ->
            PushCampaignContextContracts.canonicalize(
                PushCampaignContextContracts.CURRENT_VERSION,
                List.of(),
                "{\"schemaVersion\":\"wrong\"}"
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("does not match");

        assertThatThrownBy(() ->
            PushCampaignContextContracts.canonicalize(
                PushCampaignContextContracts.CURRENT_VERSION,
                List.of(),
                "{\"schemaVersion\":\"push-campaign-context-v2\","
                    + "\"schemaVersion\":\"push-campaign-context-v2\"}"
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("valid JSON");
    }
}
