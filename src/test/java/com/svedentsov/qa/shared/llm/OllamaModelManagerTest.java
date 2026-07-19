package com.svedentsov.qa.shared.llm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OllamaModelManagerTest {

    @Test
    void modelAliasesPreserveExactLatestTag() {
        assertThat(OllamaModelManager.modelAliases("gpt-oss:latest"))
                .containsExactly(
                        "gpt-oss:latest",
                        "gpt-oss"
                );
    }

    @Test
    void modelAliasesPreserveVersionedTagWithoutSyntheticRewrite() {
        assertThat(OllamaModelManager.modelAliases("gpt-oss:20b"))
                .containsExactly("gpt-oss:20b");
    }

}
