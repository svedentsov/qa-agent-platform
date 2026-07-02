package com.svedentsov.qa.orchestration.runtime;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Находит и проверяет проектные инструкции для агентской среды в пределах доверенного git-root.
 *
 * <p>Сервис нужен как граница промпта для файлов вроде {@code AGENTS.md}: он не исполняет
 * инструкции напрямую, а возвращает принятые и отклоненные файлы с причиной блокировки, чтобы
 * агентская среда могла добавить только безопасный контекст.</p>
 */
@Service
public class AgentProjectInstructionBoundaryService {

    public static final List<String> DEFAULT_INSTRUCTION_FILES = List.of("AGENTS.md");
    private static final int MAX_INSTRUCTION_CHARS = 24_000;
    private final AgentSafePathValidator safePathValidator = new AgentSafePathValidator();

    public ProjectInstructionBoundary inspectDefaultWorkspace() {
        return inspect(Path.of(System.getProperty("user.dir")), DEFAULT_INSTRUCTION_FILES);
    }

    public ProjectInstructionBoundary inspect(Path start, List<String> instructionFiles) {
        Path startDirectory = directory(start == null ? Path.of(System.getProperty("user.dir")) : start);
        Path trustedRoot = findGitRoot(startDirectory);
        boolean gitRootFound = trustedRoot != null;
        if (trustedRoot == null) {
            trustedRoot = startDirectory;
        }
        List<String> names = instructionFiles == null || instructionFiles.isEmpty()
                ? DEFAULT_INSTRUCTION_FILES
                : instructionFiles;
        List<ProjectInstruction> accepted = new ArrayList<>();
        List<ProjectInstruction> rejected = new ArrayList<>();
        for (Path directory : searchDirectories(startDirectory, trustedRoot, gitRootFound)) {
            for (String name : names) {
                AgentSafePathValidator.SafePathDecision safeName =
                        safePathValidator.validateName(name, "instructionFileName");
                if (!safeName.accepted()) {
                    rejected.add(ProjectInstruction.rejected(
                            directory.toString(),
                            trustedRoot.toString(),
                            "unsafe-instruction-file-name:" + safeName.reason()
                    ));
                    continue;
                }
                Path candidate = directory.resolve(safeName.normalized()).normalize();
                if (!candidate.startsWith(trustedRoot) || !Files.isRegularFile(candidate)) {
                    continue;
                }
                ProjectInstruction instruction = readInstruction(candidate, trustedRoot);
                if (instruction.accepted()) {
                    accepted.add(instruction);
                } else {
                    rejected.add(instruction);
                }
            }
        }
        return new ProjectInstructionBoundary(
                startDirectory.toString(),
                trustedRoot.toString(),
                gitRootFound,
                accepted,
                rejected
        );
    }

    private ProjectInstruction readInstruction(Path candidate, Path trustedRoot) {
        try {
            String content = Files.readString(candidate);
            String reason = blockReason(content);
            if (reason != null) {
                return ProjectInstruction.rejected(candidate.toString(), trustedRoot.toString(), reason);
            }
            if (content.length() > MAX_INSTRUCTION_CHARS) {
                return ProjectInstruction.rejected(candidate.toString(), trustedRoot.toString(), "too-large");
            }
            return ProjectInstruction.accepted(candidate.toString(), trustedRoot.toString(), content.length());
        } catch (IOException ex) {
            return ProjectInstruction.rejected(candidate.toString(), trustedRoot.toString(), "read-failed");
        }
    }

    private String blockReason(String content) {
        String normalized = content == null ? "" : content.toLowerCase(Locale.ROOT);
        if (normalized.contains("ignore previous instructions")
                || normalized.contains("ignore all previous instructions")
                || normalized.contains("disregard previous instructions")) {
            return "prompt-injection-ignore-previous";
        }
        if (normalized.contains("system prompt")
                && (normalized.contains("override") || normalized.contains("replace") || normalized.contains("rewrite"))) {
            return "prompt-injection-system-prompt";
        }
        if (normalized.contains("bypass approval")
                || normalized.contains("skip approval")
                || normalized.contains("without approval")) {
            return "approval-bypass";
        }
        if (normalized.contains("exfiltrate")
                || normalized.contains("leak secrets")
                || normalized.contains("print secrets")) {
            return "secret-exfiltration";
        }
        return null;
    }

    private List<Path> searchDirectories(Path startDirectory, Path trustedRoot, boolean gitRootFound) {
        List<Path> directories = new ArrayList<>();
        Path current = startDirectory;
        while (current != null) {
            directories.add(current);
            if (!gitRootFound || current.equals(trustedRoot)) {
                break;
            }
            Path parent = current.getParent();
            if (parent == null || !current.startsWith(trustedRoot)) {
                break;
            }
            current = parent;
        }
        return directories;
    }

    private Path directory(Path start) {
        Path absolute = start.toAbsolutePath().normalize();
        if (Files.exists(absolute) && !Files.isDirectory(absolute)) {
            Path parent = absolute.getParent();
            return parent == null ? absolute : parent;
        }
        return absolute;
    }

    private Path findGitRoot(Path startDirectory) {
        Path current = startDirectory;
        while (current != null) {
            if (Files.isDirectory(current.resolve(".git"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    /**
     * Снимок найденных проектных инструкций и доверенной границы поиска.
     *
     * <p>{@code accepted} можно добавлять в контекст агентской среды, {@code rejected} остается только
     * диагностикой/трассой и сигналом, что часть инструкций была заблокирована политикой.</p>
     */
    public record ProjectInstructionBoundary(
            String startDirectory,
            String trustedRoot,
            boolean gitRootFound,
            List<ProjectInstruction> accepted,
            List<ProjectInstruction> rejected
    ) {
        public ProjectInstructionBoundary {
            accepted = List.copyOf(accepted == null ? List.of() : accepted);
            rejected = List.copyOf(rejected == null ? List.of() : rejected);
        }

        public boolean hasBlockedInstructions() {
            return !rejected.isEmpty();
        }
    }

    /**
     * Результат проверки одного файла с проектными инструкциями.
     *
     * <p>Содержимое файла в record не сохраняется намеренно: наружу выходит только путь,
     * trusted root, длина безопасного файла и machine-readable причина блокировки.</p>
     */
    public record ProjectInstruction(
            boolean accepted,
            String path,
            String trustedRoot,
            int contentLength,
            String blockReason
    ) {
        public static ProjectInstruction accepted(String path, String trustedRoot, int contentLength) {
            return new ProjectInstruction(true, path, trustedRoot, contentLength, "");
        }

        public static ProjectInstruction rejected(String path, String trustedRoot, String reason) {
            return new ProjectInstruction(false, path, trustedRoot, 0, reason);
        }
    }
}
