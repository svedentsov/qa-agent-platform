package com.svedentsov.qa.orchestration.retirement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/** Conservative source scan: every uncertain or unreadable location prevents a zero-consumer claim. */
public final class LegacyConsumerInventoryScanner {

    private static final String RETIREMENT_PACKAGE =
        "src/main/java/com/svedentsov/qa/orchestration/retirement/";
    private static final String RETIREMENT_TEST_PACKAGE =
        "src/test/java/com/svedentsov/qa/orchestration/retirement/";
    private static final Set<String> TEXT_EXTENSIONS = Set.of(
        ".java", ".kt", ".groovy", ".gradle", ".js", ".jsx", ".ts", ".tsx",
        ".json", ".yaml", ".yml", ".properties", ".sql"
    );
    private static final List<String> LEGACY_MARKERS = List.of(
        "@deprecated",
        "compatibility constructor",
        "compatibility-only",
        "backward-compatible",
        "legacy dto entry point",
        "extends legacy",
        "class legacy",
        "interface legacy",
        "record legacy"
    );

    private final LegacyRetirementHashing hashing;

    public LegacyConsumerInventoryScanner() {
        this(new LegacyRetirementHashing());
    }

    LegacyConsumerInventoryScanner(LegacyRetirementHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public ConsumerInventorySnapshot scan(
        Path workspaceRoot,
        RegistrySnapshot registry,
        String sourceRevision,
        Instant observedAt
    ) {
        Objects.requireNonNull(registry, "registry");
        return scan(workspaceRoot, registry, sourceRevision, observedAt, registry.requiredScanRoots());
    }

    public ConsumerInventorySnapshot scan(
        Path workspaceRoot,
        RegistrySnapshot registry,
        String sourceRevision,
        Instant observedAt,
        Set<String> requestedRoots
    ) {
        Path root = Objects.requireNonNull(workspaceRoot, "workspaceRoot").toAbsolutePath().normalize();
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(observedAt, "observedAt");
        Set<String> requested = requestedRoots.stream()
            .map(LegacyRetirementContracts::normalizePath)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Set<String> scanned = new LinkedHashSet<>();
        List<String> errors = new ArrayList<>();
        Map<String, SourceFile> files = new LinkedHashMap<>();

        for (String requestedRoot : requested.stream().sorted().toList()) {
            Path scanRoot = root.resolve(requestedRoot).normalize();
            if (!scanRoot.startsWith(root) || !Files.isDirectory(scanRoot)) {
                errors.add("Missing scan root: " + requestedRoot);
                continue;
            }
            try (Stream<Path> stream = Files.walk(scanRoot)) {
                for (Path file : stream.filter(Files::isRegularFile).filter(this::isTextFile).toList()) {
                    String relative = normalize(root.relativize(file));
                    try {
                        files.put(relative, new SourceFile(
                            relative,
                            Files.readString(file, StandardCharsets.UTF_8)));
                    } catch (IOException error) {
                        errors.add("Unreadable source: " + relative + " (" + error.getClass().getSimpleName() + ")");
                    }
                }
                scanned.add(requestedRoot);
            } catch (IOException error) {
                errors.add("Cannot scan root: " + requestedRoot + " (" + error.getClass().getSimpleName() + ")");
            }
        }

        Map<String, ConsumerReference> references = new LinkedHashMap<>();
        Set<String> coveredIds = new LinkedHashSet<>();
        for (LegacyEntrypoint entry : registry.entries()) {
            if (declarationsAvailable(root, requested, entry, errors)) {
                coveredIds.add(entry.id());
            }
            for (SourceFile file : files.values()) {
                if (isRetirementSupport(file.path()) || entry.coversDeclaration(file.path())) {
                    continue;
                }
                for (String token : entry.consumerTokens()) {
                    int offset = file.content().indexOf(token);
                    if (offset >= 0) {
                        addReference(references, entry, file, token, offset,
                            ConsumerReferenceKind.SOURCE_REFERENCE);
                    }
                }
            }
            if (entry.frameworkWired()) {
                for (SourceFile file : files.values()) {
                    if (entry.coversDeclaration(file.path()) && hasFrameworkWiring(file.content())) {
                        int offset = firstWiringOffset(file.content());
                        addReference(references, entry, file, "framework-wiring", offset,
                            ConsumerReferenceKind.FRAMEWORK_WIRING);
                    }
                }
            }
        }

        Set<String> unregistered = findUnregisteredMarkers(registry, files.values());
        List<ConsumerReference> orderedReferences = references.values().stream()
            .sorted(Comparator.comparing(ConsumerReference::entrypointId)
                .thenComparing(ConsumerReference::sourcePath)
                .thenComparing(reference -> reference.kind().name()))
            .toList();
        InventoryStatus status = errors.isEmpty() && scanned.containsAll(requested)
            ? InventoryStatus.COMPLETE
            : InventoryStatus.INCOMPLETE;
        UUID snapshotId = UUID.randomUUID();
        String snapshotHash = hashing.consumerInventory(
            snapshotId,
            registry.manifestHash(),
            sourceRevision,
            observedAt,
            status,
            requested,
            scanned,
            coveredIds,
            orderedReferences,
            unregistered,
            errors);
        return new ConsumerInventorySnapshot(
            snapshotId,
            registry.manifestHash(),
            sourceRevision,
            observedAt,
            status,
            requested,
            scanned,
            coveredIds,
            orderedReferences,
            unregistered,
            errors,
            snapshotHash);
    }

    private boolean declarationsAvailable(
        Path workspaceRoot,
        Set<String> requestedRoots,
        LegacyEntrypoint entry,
        List<String> errors
    ) {
        boolean available = true;
        for (String declarationPath : entry.declarationPaths().stream().sorted().toList()) {
            Path resolved = workspaceRoot.resolve(declarationPath).normalize();
            if (!resolved.startsWith(workspaceRoot)) {
                errors.add("Declaration escapes workspace for " + entry.id()
                    + ": " + declarationPath);
                available = false;
                continue;
            }
            boolean coveredByRequestedRoot = requestedRoots.stream()
                .map(workspaceRoot::resolve)
                .map(Path::normalize)
                .anyMatch(scanRoot -> resolved.equals(scanRoot) || resolved.startsWith(scanRoot));
            if (!coveredByRequestedRoot) {
                errors.add("Declaration outside requested scan roots for " + entry.id()
                    + ": " + declarationPath);
                available = false;
                continue;
            }
            boolean existsAsDeclared = declarationPath.endsWith("/")
                ? Files.isDirectory(resolved)
                : Files.isRegularFile(resolved);
            if (!existsAsDeclared) {
                errors.add("Missing declaration for " + entry.id() + ": " + declarationPath);
                available = false;
            }
        }
        return available;
    }

    private void addReference(
        Map<String, ConsumerReference> references,
        LegacyEntrypoint entry,
        SourceFile file,
        String token,
        int offset,
        ConsumerReferenceKind kind
    ) {
        int line = line(file.content(), Math.max(0, offset));
        String consumerId = kind.name().toLowerCase(Locale.ROOT) + ":" + file.path() + ":" + line;
        String evidenceHash = hashing.sha256(
            entry.id() + "\n" + file.path() + "\n" + line + "\n" + token + "\n" + file.content());
        ConsumerReference reference = new ConsumerReference(
            entry.id(),
            consumerId,
            file.path() + ":" + line,
            kind,
            ConsumerState.ACTIVE,
            evidenceHash);
        references.putIfAbsent(entry.id() + "|" + consumerId, reference);
    }

    private Set<String> findUnregisteredMarkers(
        RegistrySnapshot registry,
        Iterable<SourceFile> files
    ) {
        Set<String> unregistered = new LinkedHashSet<>();
        for (SourceFile file : files) {
            if (!file.path().startsWith("src/main/java/com/svedentsov/qa/orchestration/")
                || file.path().startsWith(RETIREMENT_PACKAGE)
                || registry.entries().stream().anyMatch(entry -> entry.coversDeclaration(file.path()))) {
                continue;
            }
            String lower = file.content().toLowerCase(Locale.ROOT);
            for (String marker : LEGACY_MARKERS) {
                int offset = lower.indexOf(marker);
                if (offset >= 0) {
                    unregistered.add(file.path() + ":" + line(file.content(), offset) + " [" + marker + "]");
                }
            }
        }
        return Set.copyOf(unregistered);
    }

    private boolean hasFrameworkWiring(String content) {
        return content.contains("@Service")
            || content.contains("@Component")
            || content.contains("@RestController")
            || content.contains("@Controller");
    }

    private boolean isRetirementSupport(String path) {
        return path.startsWith(RETIREMENT_PACKAGE) || path.startsWith(RETIREMENT_TEST_PACKAGE);
    }

    private int firstWiringOffset(String content) {
        return Stream.of("@Service", "@Component", "@RestController", "@Controller")
            .mapToInt(content::indexOf)
            .filter(offset -> offset >= 0)
            .min()
            .orElse(0);
    }

    private boolean isTextFile(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return TEXT_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    private int line(String content, int offset) {
        int result = 1;
        for (int index = 0; index < Math.min(offset, content.length()); index++) {
            if (content.charAt(index) == '\n') {
                result++;
            }
        }
        return result;
    }

    private String normalize(Path path) {
        return path.toString().replace('\\', '/');
    }

    private record SourceFile(String path, String content) {
    }
}
