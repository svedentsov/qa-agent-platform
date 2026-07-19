package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ClasspathJ4DeploymentArtifactFingerprintTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void changesWhenOneLoadedApplicationClassChanges() throws Exception {
        Fixture fixture = fixture();
        ClasspathJ4DeploymentArtifactFingerprint fingerprint = fingerprint(fixture);
        String before = fingerprint.fingerprint();

        Files.writeString(fixture.applicationClass(), "class-v2");
        String after = fingerprint.fingerprint();

        assertThat(before).matches("[0-9a-f]{64}");
        assertThat(after).matches("[0-9a-f]{64}").isNotEqualTo(before);
    }

    @Test
    void changesWhenOneBuiltFrontendAssetChanges() throws Exception {
        Fixture fixture = fixture();
        ClasspathJ4DeploymentArtifactFingerprint fingerprint = fingerprint(fixture);
        String before = fingerprint.fingerprint();

        Files.writeString(fixture.frontendAsset(), "frontend-v2");
        String after = fingerprint.fingerprint();

        assertThat(before).matches("[0-9a-f]{64}");
        assertThat(after).matches("[0-9a-f]{64}").isNotEqualTo(before);
    }

    private ClasspathJ4DeploymentArtifactFingerprint fingerprint(Fixture fixture) {
        return new ClasspathJ4DeploymentArtifactFingerprint(
                fixture.classesRoot(), fixture.resourcesRoot());
    }

    private Fixture fixture() throws Exception {
        Path classes = temporaryDirectory.resolve("classes");
        Path resources = temporaryDirectory.resolve("resources");
        Path applicationClass = classes.resolve("com/svedentsov/qa/Application.class");
        Path frontendAsset = resources.resolve("static/assets/app.js");
        Path migration = resources.resolve(
                "db/migration/V409__Harden_j4_deployment_proof_versions.sql");
        Files.createDirectories(applicationClass.getParent());
        Files.createDirectories(frontendAsset.getParent());
        Files.createDirectories(migration.getParent());
        Files.writeString(applicationClass, "class-v1");
        Files.writeString(frontendAsset, "frontend-v1");
        Files.writeString(migration, "migration-v409");
        Files.writeString(resources.resolve("application.yml"), "server.port: 8080");
        return new Fixture(classes, resources, applicationClass, frontendAsset);
    }

    private record Fixture(
            Path classesRoot,
            Path resourcesRoot,
            Path applicationClass,
            Path frontendAsset
    ) {
    }
}
