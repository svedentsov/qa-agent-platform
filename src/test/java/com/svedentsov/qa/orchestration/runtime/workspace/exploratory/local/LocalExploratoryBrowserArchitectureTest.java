package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalExploratoryBrowserArchitectureTest {

    @Test
    void localAdapterGuardsEveryNetworkChannelAndNeverWritesRawHar() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/exploratory/local/LocalIsolatedPlaywrightBrowserAdapter.java"));

        assertTrue(source.contains("context.route(\"**/*\""));
        assertTrue(source.contains("context.routeWebSocket(\"**\""));
        assertTrue(source.contains("context.onPage(page ->"));
        assertTrue(source.contains("ServiceWorkerPolicy.BLOCK"));
        assertTrue(source.contains("setAcceptDownloads(false)"));
        assertTrue(source.contains("--disable-background-networking"));
        assertTrue(source.contains("--no-proxy-server"));
        assertTrue(source.contains("--dns-prefetch-disable"));
        assertTrue(source.contains("destroyBlocking(session)"));
        assertTrue(source.contains("sanitizeScreenshot(sourceScreenshot)"));
        assertFalse(source.contains("setRecordHarPath"));
        assertFalse(source.contains("UserBehaviorSimulatorAgent"));
        assertFalse(source.contains("PlaywrightActionService"));
        String storage = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/exploratory/local/LocalExploratoryRunStorage.java"));
        assertTrue(storage.contains("MARKER_VERSION"));
        assertTrue(storage.contains("requireOwned(layout)"));
        assertTrue(storage.contains("LinkOption.NOFOLLOW_LINKS"));
        assertTrue(storage.contains("attributes.isOther()"));
        assertTrue(storage.contains("requireTreeSafe(layout.runRoot())"));
    }

    @Test
    void playWrightDependencyDoesNotLeakIntoTheCoreJourneySlice() throws Exception {
        Path core = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/exploratory");
        String sources;
        try (var files = Files.walk(core)) {
            sources = files.filter(path -> path.toString().endsWith(".java"))
                    .map(this::read).reduce("", (left, right) -> left + '\n' + right);
        }
        assertFalse(sources.contains("import com.microsoft.playwright"));
    }

    @Test
    void localAdapterNeedsExplicitLocalOrTestActivationAndHumanReviewHasNoFakeFallback()
            throws Exception {
        String localConfiguration = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/exploratory/local/LocalExploratoryBrowserConfiguration.java"));
        String executors = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/J4WorkspaceJourneyExecutorConfiguration.java"));
        String humanSource = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/J4HumanReviewClaimSource.java"));

        assertTrue(localConfiguration.contains("@Profile({\"local\", \"test\"})"));
        assertTrue(localConfiguration.contains(
                "name = \"qa.orchestration.j4.local-browser.enabled\""));
        assertTrue(executors.contains("J4HumanReviewClaimSource.class"));
        assertTrue(executors.contains("ExploratoryHumanReviewVerifier.class"));
        assertFalse(humanSource.contains("@Component"));
        assertFalse(humanSource.contains("class "));
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
