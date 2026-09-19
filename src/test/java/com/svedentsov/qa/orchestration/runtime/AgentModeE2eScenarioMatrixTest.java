package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AgentModeE2eScenarioMatrixTest {

    private static final Path CONTRACT_MODULE =
            Path.of("src/main/resources/frontend/e2e/fixtures/agent-mode-ui-contract.ts");
    private static final Path MATRIX_SPEC =
            Path.of("src/main/resources/frontend/e2e/agent-mode-matrix.spec.ts");
    private static final Path LEGACY_JSON =
            Path.of("src/main/resources/frontend/e2e/fixtures/agent-mode-ui-contract.json");

    @Test
    void agentModeMatrixUsesSingleInMemoryTypescriptContract() throws IOException {
        String contractModule = Files.readString(CONTRACT_MODULE);
        String matrixSpec = Files.readString(MATRIX_SPEC);

        assertThat(Files.exists(LEGACY_JSON)).isFalse();
        assertThat(contractModule)
                .contains("const contract: AgentModeUiContractDefinition = {")
                .doesNotContain("readFileSync")
                .doesNotContain("agent-mode-ui-contract.json");
        assertThat(matrixSpec)
                .contains("from './fixtures/agent-mode-ui-contract';")
                .doesNotContain("agent-mode-ui-contract.json");
    }
}
