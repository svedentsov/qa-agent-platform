package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Finds only tests that really exist in the exact J2 head commit. */
@Component
public final class LocalAffectedTestResolverAdapter implements AffectedTestResolverPort {

    private final AgentTaskWorkspaceRepository workspaces;
    private final WorkspaceCanonicalPathPolicy paths;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public LocalAffectedTestResolverAdapter(
            AgentTaskWorkspaceRepository workspaces,
            WorkspaceCanonicalPathPolicy paths,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.workspaces = Objects.requireNonNull(workspaces, "workspaces");
        this.paths = Objects.requireNonNull(paths, "paths");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public Mono<AffectedTestSet> resolve(DiffSnapshot snapshot, ChangeImpact impact) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(impact, "impact");
        if (!snapshot.snapshotHash().equals(impact.diffSnapshotHash())) {
            return Mono.error(new SecurityException("J2_IMPACT_SNAPSHOT_BINDING_MISMATCH"));
        }
        return workspaces.findById(snapshot.workspaceId())
                .switchIfEmpty(Mono.error(new IllegalStateException("J2_WORKSPACE_NOT_FOUND")))
                .flatMap(workspace -> Mono.fromCallable(() -> resolveBlocking(workspace, snapshot, impact))
                        .subscribeOn(Schedulers.boundedElastic()));
    }

    private AffectedTestSet resolveBlocking(
            AgentTaskWorkspace workspace,
            DiffSnapshot snapshot,
            ChangeImpact impact
    ) throws Exception {
        Path repositoryRoot = paths.resolveRepositoryRoot(workspace.getRepoRoot());
        Path worktree = paths.resolveExistingWorktree(repositoryRoot, workspace.getWorktreePath());
        try (Repository repository = new FileRepositoryBuilder()
                .setWorkTree(worktree.toFile()).findGitDir(worktree.toFile()).build()) {
            ObjectId head = repository.resolve(snapshot.head().commitHash() + "^{commit}");
            if (head == null || !head.name().equals(snapshot.head().commitHash())) {
                throw new SecurityException("J2_HEAD_COMMIT_MISSING");
            }
            List<String> testPaths = testPaths(repository, head);
            Map<String, List<String>> fallbackCoverage = fallbackCoverage(
                    testPaths, impact.unknownAreas());
            List<AffectedTest> tests = new ArrayList<>();
            for (String testPath : testPaths) {
                List<ImpactTarget> directTargets = directTargets(testPath, impact.targets());
                List<String> coveredUnknownAreaCodes = fallbackCoverage.getOrDefault(
                        testPath, List.of());
                boolean fallback = !coveredUnknownAreaCodes.isEmpty();
                if (directTargets.isEmpty() && !fallback) {
                    continue;
                }
                List<ImpactTarget> selectedTargets = fallback ? impact.targets() : directTargets;
                Set<SelectionReason> reasons = new LinkedHashSet<>();
                if (!directTargets.isEmpty()) reasons.add(SelectionReason.DIRECT_FILE_MAPPING);
                if (fallback) reasons.add(SelectionReason.RISK_FALLBACK);
                String mappingHash = sha256("j2-test-mapping-v1\n"
                        + snapshot.snapshotHash() + '\0' + impact.impactHash() + '\0'
                        + testPath + '\0'
                        + reasons.stream().map(Enum::name).sorted()
                            .collect(java.util.stream.Collectors.joining(",")) + '\0'
                        + selectedTargets.stream().map(ImpactTarget::targetId).sorted()
                            .collect(java.util.stream.Collectors.joining(",")) + '\0'
                        + coveredUnknownAreaCodes.stream().sorted()
                            .collect(java.util.stream.Collectors.joining(",")));
                EvidenceRef evidence = new EvidenceRef(
                        java.util.UUID.nameUUIDFromBytes(("j2-test-mapping\n" + mappingHash)
                                .getBytes(StandardCharsets.UTF_8)),
                        EvidenceKind.TEST_MAPPING, mappingHash,
                        EvidenceIntegrity.VERIFIED, "git-tree-test-mapping", testPath,
                        snapshot.observedAt());
                tests.add(new AffectedTest(
                        testId(testPath), testType(testPath), testPath, 0, 0, 0,
                        fallback ? 5_000 : 8_000,
                        highestRisk(selectedTargets),
                        selectedTargets.stream().map(ImpactTarget::targetId).sorted().toList(),
                        coveredUnknownAreaCodes,
                        reasons, List.of(evidence)));
            }
            tests.sort(Comparator.comparing(AffectedTest::testId));
            AffectedTestSet unhashed = new AffectedTestSet(
                    snapshot.snapshotHash(), impact.impactHash(), tests, impact.unknownAreas(), "0".repeat(64));
            return new AffectedTestSet(
                    unhashed.diffSnapshotHash(), unhashed.impactHash(), unhashed.tests(),
                    unhashed.unknownAreas(), RegressionHashing.affectedTestSetHash(unhashed));
        }
    }

    private List<String> testPaths(Repository repository, ObjectId head) throws Exception {
        List<String> result = new ArrayList<>();
        try (TreeWalk walk = new TreeWalk(repository)) {
            walk.addTree(repository.parseCommit(head).getTree());
            walk.setRecursive(true);
            while (walk.next()) {
                String path = walk.getPathString();
                if (isRunnableGradleTestPath(path)) {
                    result.add(path);
                }
            }
        }
        return result.stream().sorted().toList();
    }

    /**
     * The production J2 runner executes Gradle/JVM test selectors. Returning a JavaScript or
     * Python file here would create a plan that the configured runner can never execute.
     * Unsupported test stacks therefore remain visible as an uncovered/unknown area and make
     * the plan fail closed instead of producing a false runnable test identifier.
     */
    private boolean isRunnableGradleTestPath(String path) {
        String value = path.toLowerCase(Locale.ROOT);
        boolean testDirectory = value.contains("/src/test/") || value.startsWith("src/test/")
                || value.contains("/test/") || value.contains("/tests/");
        boolean testName = value.matches(".*(?:test|tests|spec)\\.(?:java|kt|groovy)$");
        return testName && testDirectory;
    }

    private List<ImpactTarget> directTargets(String testPath, List<ImpactTarget> targets) {
        String testName = normalizedBaseName(testPath).replaceAll("(?:tests?|spec)$", "");
        List<ImpactTarget> result = new ArrayList<>();
        for (ImpactTarget target : targets) {
            boolean matched = target.changedPaths().stream().anyMatch(testPath::equals)
                    || target.changedPaths().stream()
                        .map(this::normalizedBaseName)
                        .anyMatch(name -> !name.isBlank()
                                && (testName.equals(name) || testName.contains(name)));
            if (matched) {
                result.add(target);
            }
        }
        return result;
    }

    private Map<String, List<String>> fallbackCoverage(
            List<String> tests,
            List<UnknownArea> unknownAreas
    ) {
        Map<String, List<String>> selected = new LinkedHashMap<>();
        for (UnknownArea area : unknownAreas) {
            String best = tests.stream()
                    .min(Comparator
                            .comparingInt((String test) -> fallbackDistance(test, area.changedPaths()))
                            .thenComparing(test -> test))
                    .orElse(null);
            if (best != null) {
                List<String> codes = new ArrayList<>(selected.getOrDefault(best, List.of()));
                codes.add(area.code());
                selected.put(best, codes.stream().sorted().toList());
            }
        }
        return Map.copyOf(selected);
    }

    private int fallbackDistance(String testPath, List<String> changedPaths) {
        String testBase = normalizedBaseName(testPath).replaceAll("(?:tests?|spec)$", "");
        for (String changed : changedPaths) {
            if (testBase.equals(normalizedBaseName(changed))) return 0;
        }
        String testModule = modulePrefix(testPath);
        if (changedPaths.stream().map(this::modulePrefix).anyMatch(testModule::equals)) return 1;
        return 2;
    }

    private String modulePrefix(String path) {
        int marker = path.indexOf("/src/");
        return marker < 0 ? "" : path.substring(0, marker);
    }

    private String normalizedBaseName(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int extension = name.indexOf('.');
        return (extension < 0 ? name : name.substring(0, extension))
                .replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private String testId(String path) {
        if (path.endsWith(".java") || path.endsWith(".kt") || path.endsWith(".groovy")) {
            int marker = path.indexOf("/src/test/");
            String relative = marker >= 0 ? path.substring(marker + "/src/test/".length())
                    : path.substring("src/test/".length());
            int language = relative.indexOf('/');
            if (language >= 0 && Set.of("java", "kotlin", "groovy").contains(relative.substring(0, language))) {
                relative = relative.substring(language + 1);
            }
            return relative.replaceFirst("\\.(java|kt|groovy)$", "").replace('/', '.');
        }
        throw new IllegalArgumentException("J2_LOCAL_GRADLE_TEST_PATH_UNSUPPORTED");
    }

    private TestType testType(String path) {
        String value = path.toLowerCase(Locale.ROOT);
        if (value.contains("security") || value.contains("auth")) return TestType.SECURITY;
        if (value.contains("contract")) return TestType.CONTRACT;
        if (value.contains("e2e") || value.contains("endtoend")) return TestType.E2E;
        if (value.contains("integration") || value.contains("it.")) return TestType.INTEGRATION;
        return TestType.UNIT;
    }

    private RiskLevel highestRisk(List<ImpactTarget> targets) {
        return targets.stream().map(ImpactTarget::risk)
                .max(Comparator.comparingInt(RiskLevel::weight)).orElse(RiskLevel.MEDIUM);
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
