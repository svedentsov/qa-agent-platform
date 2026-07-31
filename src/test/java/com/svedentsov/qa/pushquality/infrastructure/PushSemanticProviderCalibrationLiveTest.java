package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in real-runtime smoke. It is intentionally excluded from normal tests.
 */
@EnabledIfEnvironmentVariable(
        named = "PCQG_SEMANTIC_LIVE",
        matches = "true"
)
@Tag("push-quality-live")
class PushSemanticProviderCalibrationLiveTest {

    @Test
    void pinnedRuntimeProducesStrictGroundedOutputForEveryTaskType() {
        String baseUrl = System.getenv()
                .getOrDefault(
                        "PCQG_SEMANTIC_BASE_URL",
                        "http://127.0.0.1:11435"
                );
        String selectedValue = System.getenv()
                .getOrDefault("PCQG_SEMANTIC_TASKS", "");
        List<SemanticTaskType> selectedTasks = selectedValue.isBlank()
                ? List.of(SemanticTaskType.values())
                : Arrays.stream(selectedValue.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(SemanticTaskType::valueOf)
                .toList();
        int maximumCases = boundedInteger(
                "PCQG_SEMANTIC_CASES",
                1,
                PushSemanticProviderCalibrationLiveMain
                        .MAX_DEVELOPMENT_SMOKE_CASES
        );
        int repeatCount = boundedInteger(
                "PCQG_SEMANTIC_REPEATS",
                1,
                3
        );
        var evidence = PushSemanticProviderCalibrationLiveMain.run(
                baseUrl,
                selectedTasks,
                maximumCases,
                repeatCount
        );
        evidence.forEach(value -> System.out.println(
                PushSemanticProviderCalibrationLiveMain.format(value)
        ));

        assertThat(evidence)
                .hasSize(selectedTasks.size())
                .allSatisfy(value -> {
                    assertThat(value.valid()).isTrue();
                    assertThat(value.oracleConformant()).isTrue();
                    assertThat(value.runtimeUnavailable()).isFalse();
                    assertThat(value.terminalInvalid()).isFalse();
                    assertThat(value.inputTokens()).isPositive();
                    assertThat(value.outputTokens()).isPositive();
                    assertThat(value.latencyMillis()).isPositive();
                });
    }

    private static int boundedInteger(
            String environmentName,
            int defaultValue,
            int maximum
    ) {
        String value = System.getenv()
                .getOrDefault(environmentName, "");
        int parsed = value.isBlank()
                ? defaultValue
                : Integer.parseInt(value);
        if (parsed < 1 || parsed > maximum) {
            throw new IllegalArgumentException(
                    environmentName + " is outside its safe bound"
            );
        }
        return parsed;
    }
}
