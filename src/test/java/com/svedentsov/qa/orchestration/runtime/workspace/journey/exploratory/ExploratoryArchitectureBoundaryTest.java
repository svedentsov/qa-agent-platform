package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExploratoryArchitectureBoundaryTest {

    @Test
    void sliceUsesPortsAndDoesNotReachExistingWorkspaceOrBrowserImplementations() throws Exception {
        Path root = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/exploratory");
        String sources;
        try (Stream<Path> files = Files.walk(root)) {
            sources = files.filter(path -> path.toString().endsWith(".java"))
                .map(this::read)
                .reduce("", (left, right) -> left + "\n" + right);
        }

        assertTrue(sources.contains("interface ExploratoryBrowserPort"));
        assertTrue(sources.contains("interface ExploratoryBrowserReceiptVerifier"));
        assertFalse(sources.contains("AgentTaskWorkspaceService"));
        assertFalse(sources.contains("ExploratoryUiRouteProvider"));
        assertFalse(sources.contains("runtime.workspace.execution"));
        assertFalse(sources.contains("runtime.workspace.verification"));
        assertFalse(sources.contains("runtime.workspace.readiness"));
        assertFalse(sources.contains("import org.openqa.selenium"));
        assertFalse(sources.contains("import com.microsoft.playwright"));
        assertFalse(sources.contains("browser:control"));
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
