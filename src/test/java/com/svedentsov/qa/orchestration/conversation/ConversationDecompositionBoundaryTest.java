package com.svedentsov.qa.orchestration.conversation;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationDecompositionBoundaryTest {

    private static final Path ORCHESTRATION = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration"
    );

    @Test
    void legacyDialogManagerAndItsOverloadSurfaceAreRemoved() throws Exception {
        assertThat(ORCHESTRATION.resolve("DialogManager.java")).doesNotExist();
        try (var files = Files.walk(ORCHESTRATION)) {
            List<Path> offenders = files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> source(path).contains("DialogManager"))
                    .toList();
            assertThat(offenders).isEmpty();
        }
    }

    @Test
    void turnWriterExposesOneCanonicalWriteOperation() {
        List<Method> publicOperations = Arrays.stream(TurnWriter.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .filter(method -> !method.isSynthetic())
                .toList();

        assertThat(publicOperations)
                .extracting(Method::getName)
                .containsExactly("save");
        assertThat(publicOperations.getFirst().getParameterTypes())
                .containsExactly(SaveTurnCommand.class);
    }

    @Test
    void transactionalBoundariesDoNotHideProjectionSubscriptions() {
        for (String relative : List.of(
                "conversation/TurnAcceptanceService.java",
                "conversation/TurnWriter.java"
        )) {
            Path file = ORCHESTRATION.resolve(relative);
            String source = source(file);
            assertThat(source)
                    .doesNotContain("ObjectProvider")
                    .doesNotContain("indexMessages")
                    .doesNotContain("recordTurnBestEffort")
                    .doesNotContain(".subscribe(");
            assertThat(source.lines().count()).isLessThanOrEqualTo(300);
        }
    }

    @Test
    void projectionListenersRemainComposedReactivePublishers() {
        for (String relative : List.of(
                "conversation/projection/MessageIndexingListener.java",
                "conversation/projection/TrajectoryListener.java"
        )) {
            assertThat(source(ORCHESTRATION.resolve(relative)))
                    .doesNotContain(".subscribe(")
                    .doesNotContain("onErrorResume(error -> Mono.empty())");
        }
    }

    private static String source(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception error) {
            throw new IllegalStateException("Unable to inspect " + path, error);
        }
    }
}
