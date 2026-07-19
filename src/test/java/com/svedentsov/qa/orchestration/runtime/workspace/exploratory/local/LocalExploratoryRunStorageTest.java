package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalExploratoryRunStorageTest {

    @TempDir Path temporary;

    @Test
    void scrubLeavesForeignDirectoryUntouched() throws Exception {
        SanitizedExploratoryArtifactStore artifacts = artifactStore(temporary.resolve("store"));
        Path foreign = artifacts.storageRoot().resolve("runs").resolve(UUID.randomUUID().toString());
        Files.createDirectory(foreign);
        Files.writeString(foreign.resolve(LocalExploratoryRunStorage.MARKER_FILE), "foreign-owner");
        Files.writeString(foreign.resolve("foreign-data"), "must-stay");

        new LocalExploratoryRunStorage(artifacts.storageRoot()).scrubOwnedOrphans();

        assertTrue(Files.isDirectory(foreign));
        assertTrue(Files.isRegularFile(foreign.resolve("foreign-data")));
    }

    @Test
    void scrubDeletesOnlyAnExactlyMarkedOwnedOrphan() throws Exception {
        SanitizedExploratoryArtifactStore artifacts = artifactStore(temporary.resolve("store"));
        LocalExploratoryRunStorage storage = new LocalExploratoryRunStorage(artifacts.storageRoot());
        UUID sessionId = UUID.randomUUID();
        LocalExploratoryRunStorage.RunLayout layout = storage.create(sessionId);
        Files.writeString(layout.profileRoot().resolve("owned-data"), "remove-me");

        new LocalExploratoryRunStorage(artifacts.storageRoot()).scrubOwnedOrphans();

        assertFalse(Files.exists(layout.runRoot()));
    }

    @Test
    void ownedTreeWithSymlinkOrReparsePointIsRejectedBeforeDeletion() throws Exception {
        SanitizedExploratoryArtifactStore artifacts = artifactStore(temporary.resolve("store"));
        LocalExploratoryRunStorage storage = new LocalExploratoryRunStorage(artifacts.storageRoot());
        LocalExploratoryRunStorage.RunLayout layout = storage.create(UUID.randomUUID());
        Path target = temporary.resolve("outside-target");
        Files.createDirectory(target);
        Files.writeString(target.resolve("outside-data"), "must-stay");
        Path link = layout.profileRoot().resolve("escape-link");
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | java.io.IOException error) {
            assumeTrue(false, "Symbolic links are unavailable in this environment");
        }

        assertThrows(IllegalStateException.class,
                () -> storage.scrubOwnedOrphans());
        assertTrue(Files.exists(layout.runRoot()));
        assertTrue(Files.isRegularFile(target.resolve("outside-data")));
    }

    @Test
    void storageRootWhoseParentChainContainsSymlinkIsRejected() throws Exception {
        Path realParent = temporary.resolve("real-parent");
        Files.createDirectory(realParent);
        Path linkedParent = temporary.resolve("linked-parent");
        try {
            Files.createSymbolicLink(linkedParent, realParent);
        } catch (UnsupportedOperationException | java.io.IOException error) {
            assumeTrue(false, "Symbolic links are unavailable in this environment");
        }

        assertThrows(SecurityException.class,
                () -> artifactStore(linkedParent.resolve("store")));
        assertFalse(Files.exists(realParent.resolve("store")));
    }

    private SanitizedExploratoryArtifactStore artifactStore(Path root) {
        LocalExploratoryBrowserProperties properties = new LocalExploratoryBrowserProperties(
                true, root, null, null, null, 0, true,
                "http://127.0.0.1:8080/", Duration.ofMinutes(5));
        return new SanitizedExploratoryArtifactStore(
                properties, new ObjectMapper().findAndRegisterModules());
    }
}
