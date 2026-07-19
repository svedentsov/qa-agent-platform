package com.svedentsov.qa.assistant.contract;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantContractBoundaryTest {

    @Test
    void contractHasNoFrameworkOrConcreteFeatureDependencies() throws Exception {
        Path root = Path.of("src/main/java/com/svedentsov/qa/assistant/contract");
        List<String> sources;
        try (var files = Files.walk(root)) {
            sources = files.filter(path -> path.toString().endsWith(".java"))
                    .map(this::read)
                    .toList();
        }

        assertThat(sources).isNotEmpty();
        assertThat(String.join("\n", sources))
                .doesNotContain("org.springframework")
                .doesNotContain("reactor.core")
                .doesNotContain("com.fasterxml.jackson")
                .doesNotContain("jakarta.")
                .doesNotContain("com.svedentsov.qa.orchestration")
                .doesNotContain("com.svedentsov.qa.chat")
                .doesNotContain("com.svedentsov.qa.rag")
                .doesNotContain("com.svedentsov.qa.agent.");
    }

    @Test
    void versionedSchemaContainsTheExactPublicOutcomeAndErrorEnums() throws Exception {
        var root = new ObjectMapper().readTree(Files.readString(Path.of(
                "src/main/resources/assistant-contract/v1/assistant-contract-v1.schema.json"
        )));

        assertThat(root.at("/$defs/turnOutcome/enum")).hasSize(AssistantTurnOutcome.values().length);
        assertThat(root.at("/$defs/errorCode/enum")).hasSize(AssistantErrorCode.values().length);
        assertThat(root.at("/$defs/turnEventEnvelope/properties/schemaVersion/const").asInt())
                .isEqualTo(TurnEventEnvelope.CURRENT_SCHEMA_VERSION);
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
