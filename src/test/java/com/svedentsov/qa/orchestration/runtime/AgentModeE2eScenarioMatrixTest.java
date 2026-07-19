package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class AgentModeE2eScenarioMatrixTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Test
    void uiE2eScenarioMatrixKeepsMinimumRolloutGate() throws IOException {
        MatrixContract matrix;
        Path contract = Path.of("src/main/resources/frontend/e2e/fixtures/agent-mode-ui-contract.json");
        try (InputStream inputStream = Files.newInputStream(contract)) {
            matrix = objectMapper.readValue(inputStream, MatrixContract.class);
        }

        assertThat(matrix.schemaVersion()).isEqualTo(1);
        assertThat(matrix.suiteKind()).isEqualTo("ui-contract-mocked");
        assertThat(matrix.minimumRequiredScenarios()).isGreaterThanOrEqualTo(100);
        assertThat(matrix.scenarioCount()).isGreaterThanOrEqualTo(matrix.minimumRequiredScenarios());
        assertThat(matrix.automationTier()).isEqualTo("ui-contract-mocked");
        assertThat(matrix.status()).isEqualTo("automated");
        assertThat(matrix.blocks()).isNotEmpty();

        int expectedFirst = 1;
        for (ScenarioBlock block : matrix.blocks()) {
            assertThat(block.first()).isEqualTo(expectedFirst);
            assertThat(block.last()).isGreaterThanOrEqualTo(block.first());
            assertThat(block.block()).isNotBlank();
            assertThat(block.subject()).isNotBlank();
            assertThat(block.signals()).isNotEmpty().allSatisfy(signal -> assertThat(signal).isNotBlank());
            expectedFirst = block.last() + 1;
        }
        assertThat(expectedFirst).isEqualTo(matrix.scenarioCount() + 1);

        assertThat(matrix.signalOverrides())
                .extracting(SignalOverride::scenario)
                .doesNotHaveDuplicates()
                .allSatisfy(scenario -> assertThat(scenario).isBetween(1, matrix.scenarioCount()));
        assertThat(matrix.signalOverrides())
                .allSatisfy(override -> assertThat(override.signals()).isNotEmpty());

        Map<Integer, List<String>> signalOverrides = matrix.signalOverrides().stream()
                .collect(Collectors.toMap(SignalOverride::scenario, SignalOverride::signals));
        List<Scenario> scenarios = matrix.blocks().stream()
                .flatMap(block -> IntStream.rangeClosed(block.first(), block.last())
                        .mapToObj(number -> scenarioOf(matrix, block, number, signalOverrides)))
                .toList();

        assertThat(scenarios).hasSize(matrix.scenarioCount());
        assertThat(scenarios).hasSizeGreaterThanOrEqualTo(matrix.minimumRequiredScenarios());
        assertThat(scenarios)
                .extracting(Scenario::id)
                .doesNotHaveDuplicates()
                .contains("E2E-001", "E2E-023", "E2E-037", "E2E-060", "E2E-100");
        assertThat(scenarios)
                .extracting(Scenario::block)
                .contains(
                        "Agent invocation",
                        "Streaming lifecycle",
                        "Workflow trace",
                        "Runtime controls",
                        "File context",
                        "Knowledge grounding",
                        "Agent delegation",
                        "Prompt library",
                        "Model selection",
                        "Conversation history",
                        "Failure recovery",
                        "UI state and accessibility"
                );
        assertThat(scenarios)
                .allSatisfy(scenario -> {
                    assertThat(scenario.title()).isNotBlank();
                    assertThat(scenario.automationTier()).isEqualTo("ui-contract-mocked");
                    assertThat(scenario.status()).isEqualTo("automated");
                    assertThat(scenario.signals()).isNotEmpty();
                });
        assertThat(scenarios)
                .filteredOn(scenario -> scenario.id().equals("E2E-096"))
                .singleElement()
                .extracting(Scenario::signals)
                .isEqualTo(List.of("ERROR_HANDLING", "agent_runtime_final_answer"));
    }

    private static Scenario scenarioOf(
            MatrixContract matrix,
            ScenarioBlock block,
            int number,
            Map<Integer, List<String>> signalOverrides
    ) {
        String ordinal = "%03d".formatted(number);
        return new Scenario(
                "E2E-" + ordinal,
                block.block(),
                block.subject() + " contract " + ordinal,
                matrix.automationTier(),
                matrix.status(),
                signalOverrides.getOrDefault(number, block.signals())
        );
    }

    private record MatrixContract(
            int schemaVersion,
            String suiteKind,
            int minimumRequiredScenarios,
            int scenarioCount,
            String automationTier,
            String status,
            List<ScenarioBlock> blocks,
            List<SignalOverride> signalOverrides
    ) {
    }

    private record ScenarioBlock(
            int first,
            int last,
            String block,
            String subject,
            List<String> signals
    ) {
    }

    private record SignalOverride(
            int scenario,
            List<String> signals
    ) {
    }

    private record Scenario(
            String id,
            String block,
            String title,
            String automationTier,
            String status,
            List<String> signals
    ) {
    }
}
