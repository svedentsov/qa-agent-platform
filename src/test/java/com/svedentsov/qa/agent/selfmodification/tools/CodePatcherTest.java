package com.svedentsov.qa.agent.selfmodification.tools;

import com.svedentsov.qa.orchestration.runtime.AgentSafePathValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CodePatcherTest {

    @TempDir
    Path projectRoot;

    @Test
    void appendsFileInsideProjectRoot() throws Exception {
        Path file = projectRoot.resolve("allowed.txt");
        Files.writeString(file, "строка 1");

        StepVerifier.create(codePatcher().apply("allowed.txt", null, "строка 2", "append", false))
                .assertNext(result -> {
                    assertThat(result.isSuccess()).isTrue();
                    assertThat(result.getOperation()).isEqualTo("append");
                })
                .verifyComplete();

        assertThat(Files.readString(file)).isEqualTo("строка 1\nстрока 2");
    }

    @Test
    void rejectsTraversalPathBeforeModification() throws Exception {
        StepVerifier.create(codePatcher().apply("../secret.txt", null, "не писать", "append", false))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("Небезопасное значение поля patchFilePath")
                        .hasMessageContaining("путь выходит за пределы корневого каталога"))
                .verify();
    }

    @Test
    void rejectsAbsolutePathBeforeModification() throws Exception {
        Path file = projectRoot.resolve("allowed.txt").toAbsolutePath().normalize();

        StepVerifier.create(codePatcher().apply(file.toString(), null, "не писать", "append", false))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("Небезопасное значение поля patchFilePath"))
                .verify();
    }

    private CodePatcher codePatcher() throws ReflectiveOperationException, IOException {
        Files.createDirectories(projectRoot);
        CodePatcher patcher = new CodePatcher(new AgentSafePathValidator());
        setField(patcher, "projectBasePath", projectRoot.toString());
        setField(patcher, "backupDir", projectRoot.resolve("backups").toString());
        return patcher;
    }

    private void setField(CodePatcher patcher, String name, String value) throws ReflectiveOperationException {
        Field field = CodePatcher.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(patcher, value);
    }
}
