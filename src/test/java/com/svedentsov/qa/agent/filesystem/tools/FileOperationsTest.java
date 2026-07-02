package com.svedentsov.qa.agent.filesystem.tools;

import com.svedentsov.qa.orchestration.runtime.AgentSafePathValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FileOperationsTest {

    @TempDir
    Path projectRoot;

    @Test
    void readsFileInsideProjectRoot() throws Exception {
        Files.writeString(projectRoot.resolve("allowed.txt"), "локальное содержимое");

        StepVerifier.create(fileOperations().execute("read", "allowed.txt", null, null, null, false))
                .assertNext(result -> {
                    assertThat(result.isSuccess()).isTrue();
                    assertThat(result.getContent()).isEqualTo("локальное содержимое");
                })
                .verifyComplete();
    }

    @Test
    void rejectsTraversalPathBeforeFileOperation() throws Exception {
        StepVerifier.create(fileOperations().execute("read", "../secret.txt", null, null, null, false))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("Небезопасное значение поля fileSystemPath")
                        .hasMessageContaining("путь выходит за пределы корневого каталога"))
                .verify();
    }

    @Test
    void rejectsAbsolutePathBeforeFileOperation() throws Exception {
        Path absolutePath = projectRoot.resolve("allowed.txt").toAbsolutePath().normalize();

        StepVerifier.create(fileOperations().execute("read", absolutePath.toString(), null, null, null, false))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("Небезопасное значение поля fileSystemPath"))
                .verify();
    }

    private FileOperations fileOperations() throws ReflectiveOperationException, IOException {
        Files.createDirectories(projectRoot);
        FileOperations operations = new FileOperations(new AgentSafePathValidator());
        Field projectBasePath = FileOperations.class.getDeclaredField("projectBasePath");
        projectBasePath.setAccessible(true);
        projectBasePath.set(operations, projectRoot.toString());
        return operations;
    }
}
