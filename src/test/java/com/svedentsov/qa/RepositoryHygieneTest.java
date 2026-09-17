package com.svedentsov.qa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** CI repository checks formerly supplied by a removed PowerShell command. No test-value files are created. */
@Tag("repository-hygiene")
class RepositoryHygieneTest {
    private static final long MAX_BLOB_BYTES = 1_048_576;
    private static final List<Pattern> FORBIDDEN = List.of(
        Pattern.compile("(^|/)\\.agent-tmp(?:/|$)"), Pattern.compile("(?i)\\.class$"),
        Pattern.compile("(^|/)native-confirm-context\\.txt$"),
        Pattern.compile("(^|/)(?:build|target|out|node_modules)(?:/|$)"),
        Pattern.compile("(^|/)(?:playwright-report(?:-real)?|test-results(?:-real)?|allure-results)(?:/|$)"));
    private static final Pattern FILE_BACKED_TEST_DATA = Pattern.compile(
        "(?i).*(?:golden|fixture|corpus|test[-_]?data|dataset).*(?:\\.jsonl?|\\.csv|\\.tsv|\\.xlsx|\\.txt)$"
    );
    private static final List<Path> TEST_DATA_RESOURCE_ROOTS = List.of(
        Path.of("src/test/resources"),
        Path.of("src/main/resources/evaluation"),
        Path.of("src/main/resources/frontend/e2e"),
        Path.of("src/main/resources/frontend/e2e-real")
    );

    @Test void rejectsTrackedBuildArtifactsAndOversizedBlobs() throws Exception {
        var process = new ProcessBuilder("git", "-c", "core.quotepath=false", "ls-tree", "-rlz", "HEAD")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String metadata;
        try (var input = process.getInputStream()) { metadata = new String(input.readAllBytes(), StandardCharsets.UTF_8); }
        assertThat(process.waitFor()).as("git metadata read").isZero();
        var entries = new ArrayList<Entry>();
        Pattern blob = Pattern.compile("^[0-9]+\\s+blob\\s+[0-9a-f]+\\s+([0-9]+)\\t([\\s\\S]+)$");
        for (String value : metadata.split("\u0000")) {
            var match = blob.matcher(value); if (match.matches()) entries.add(new Entry(match.group(2), Long.parseLong(match.group(1))));
        }
        assertThat(entries).isNotEmpty();
        assertThat(entries.stream().filter(RepositoryHygieneTest::forbidden).map(Entry::path).toList()).as("forbidden tracked paths").isEmpty();
        assertThat(entries.stream().filter(entry -> entry.bytes() > MAX_BLOB_BYTES).map(Entry::path).toList()).as("oversized tracked blobs").isEmpty();
    }

    @Test void detectionHandlesBothRejectionsAndAllowedSourceMetadataInMemory() {
        assertThat(forbidden(new Entry(".agent-tmp/check/Compiled.class", 32))).isTrue();
        assertThat(forbidden(new Entry("module/build/output", 32))).isTrue();
        assertThat(forbidden(new Entry("module/test-results-real/result", 32))).isTrue();
        assertThat(new Entry("oversized.bin", MAX_BLOB_BYTES + 1).bytes()).isGreaterThan(MAX_BLOB_BYTES);
        assertThat(forbidden(new Entry("src/main/java/Allowed.java", 64))).isFalse();
        assertThat(fileBackedTestData(Path.of("fast-path-golden.json"))).isTrue();
        assertThat(fileBackedTestData(Path.of("configurable-evaluator-inventory-v1.json"))).isFalse();
    }

    @Test void rejectsFileBackedTestDataResourcesInTheWorkingTree() throws Exception {
        var fileBackedResources = new ArrayList<String>();
        for (Path resources : TEST_DATA_RESOURCE_ROOTS) {
            if (!Files.isDirectory(resources)) continue;
            try (var files = Files.walk(resources)) {
                fileBackedResources.addAll(files.filter(Files::isRegularFile)
                    .filter(RepositoryHygieneTest::fileBackedTestData)
                    .map(Path::toString)
                    .toList());
            }
        }
        assertThat(fileBackedResources)
            .as("test data must be created in memory or an isolated PostgreSQL database, never saved as a fixture file")
            .isEmpty();
    }

    @Test void secretScanningRemainsPinnedAndCoversCompleteGitHistory() throws Exception {
        String workflow = Files.readString(Path.of(".github/workflows/security-gates.yml"));
        assertThat(Pattern.compile("GITLEAKS_IMAGE:\\s*ghcr\\.io/gitleaks/gitleaks:v8\\.30\\.1@sha256:[0-9a-f]{64}").matcher(workflow).find()).isTrue();
        for (String required : List.of("fetch-depth:\\s*0", "\"\\$GITLEAKS_IMAGE\"\\s+detect", "--source\\s+/repo", "--redact", "--exit-code\\s+1"))
            assertThat(Pattern.compile(required).matcher(workflow).find()).as("complete-history secret scanning contract").isTrue();
        assertThat(workflow).doesNotContain("scripts/push-quality/Test-PushQualityRepositoryHygiene.ps1");
    }

    private static boolean forbidden(Entry entry) { return FORBIDDEN.stream().anyMatch(rule -> rule.matcher(entry.path().replace('\\', '/')).find()); }
    private static boolean fileBackedTestData(Path path) { return FILE_BACKED_TEST_DATA.matcher(path.toString().replace('\\', '/')).matches(); }
    private record Entry(String path, long bytes) { }
}
