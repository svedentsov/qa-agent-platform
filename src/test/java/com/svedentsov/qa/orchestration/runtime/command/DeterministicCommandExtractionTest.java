package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DeterministicCommandExtractionTest {

    @Test
    void restoresCommandFromFlatMap() {
        DeterministicCommandExtraction command = DeterministicCommandExtraction.fromMap(Map.ofEntries(
                Map.entry("domain", "TMS"),
                Map.entry("intent", "UPDATE_FIELD"),
                Map.entry("targetType", "testCase"),
                Map.entry("targetId", "114830ce-6bb5-43db-811a-01d9cc0c4db0"),
                Map.entry("field", "title"),
                Map.entry("value", "New title"),
                Map.entry("risk", "LOW"),
                Map.entry("requiresConfirmation", false),
                Map.entry("confidence", 0.99d),
                Map.entry("parserId", "test"),
                Map.entry("rawText", "change title")
        ));

        assertThat(command.domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.targetType()).isEqualTo("testCase");
        assertThat(command.targetId()).isEqualTo("114830ce-6bb5-43db-811a-01d9cc0c4db0");
        assertThat(command.field()).isEqualTo("title");
        assertThat(command.value()).isEqualTo("New title");
        assertThat(command.risk()).isEqualTo(DeterministicCommandRisk.LOW);
        assertThat(command.requiresConfirmation()).isFalse();
        assertThat(command.confidence()).isEqualTo(0.99d);
        assertThat(command.parserId()).isEqualTo("test");
        assertThat(command.rawText()).isEqualTo("change title");
    }

    @Test
    void roundTripsThroughMap() {
        DeterministicCommandExtraction source = new DeterministicCommandExtraction(
                DeterministicCommandDomain.SETTINGS,
                DeterministicCommandIntent.DISABLE,
                "systemSettings",
                "feature-x",
                "",
                "",
                DeterministicCommandRisk.HIGH,
                false,
                0.87d,
                "settings-parser",
                "disable feature x",
                Map.of("locale", "ru")
        );

        DeterministicCommandExtraction restored = DeterministicCommandExtraction.fromMap(source.toMap());

        assertThat(restored).isEqualTo(source);
        assertThat(restored.requiresConfirmation()).isTrue();
    }

    @Test
    void restoresNestedCommandPayload() {
        DeterministicCommandExtraction command = DeterministicCommandExtraction.fromMap(Map.of(
                "command", Map.of(
                        "domain", "integration",
                        "intent", "sync",
                        "targetType", "integration",
                        "targetId", "jira",
                        "risk", "high"
                )
        ));

        assertThat(command.domain()).isEqualTo(DeterministicCommandDomain.INTEGRATION);
        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.SYNC);
        assertThat(command.targetType()).isEqualTo("integration");
        assertThat(command.targetId()).isEqualTo("jira");
        assertThat(command.risk()).isEqualTo(DeterministicCommandRisk.HIGH);
        assertThat(command.requiresConfirmation()).isTrue();
    }
}
