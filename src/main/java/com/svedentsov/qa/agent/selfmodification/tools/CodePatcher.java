package com.svedentsov.qa.agent.selfmodification.tools;

import com.svedentsov.qa.agent.selfmodification.model.ModificationResult;
import com.svedentsov.qa.orchestration.runtime.AgentSafePathValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;

/**
 * Инструмент для применения патчей к файлам проекта.
 * ВНИМАНИЕ: Этот класс модифицирует реальные файлы!
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CodePatcher {

    private final AgentSafePathValidator safePathValidator;

    @Value("${app.project.base-path:./}")
    private String projectBasePath;

    @Value("${app.project.backup-dir:./backups}")
    private String backupDir;

    /**
     * Применяет патч или перезаписывает файл.
     */
    public Mono<ModificationResult> apply(String filePath, String diff, String content,
                                          String operation, boolean backup) {
        log.warn("CodePatcher: применение модификации к файлу {}", filePath);

        return Mono.fromCallable(() -> {
            Path fullPath = resolvePath(filePath);

            if (!Files.exists(fullPath)) {
                return ModificationResult.builder()
                        .filePath(filePath)
                        .operation(operation)
                        .success(false)
                        .errorMessage("Файл не найден: " + fullPath)
                        .timestamp(Instant.now())
                        .build();
            }

            // Создание backup если требуется
            String backupPath = null;
            if (backup) {
                backupPath = createBackup(fullPath);
            }

            try {
                ModificationResult result;

                switch (operation.toLowerCase()) {
                    case "patch":
                        result = applyPatch(fullPath, diff, backupPath);
                        break;
                    case "overwrite":
                        result = applyOverwrite(fullPath, content, backupPath);
                        break;
                    case "append":
                        result = applyAppend(fullPath, content, backupPath);
                        break;
                    case "prepend":
                        result = applyPrepend(fullPath, content, backupPath);
                        break;
                    default:
                        result = ModificationResult.builder()
                                .filePath(filePath)
                                .operation(operation)
                                .success(false)
                                .errorMessage("Неизвестная операция: " + operation)
                                .timestamp(Instant.now())
                                .build();
                }

                return result;

            } catch (Exception e) {
                log.error("Ошибка при модификации файла: {}", e.getMessage());

                // Восстановление из backup если есть
                if (backupPath != null) {
                    restoreBackup(fullPath, backupPath);
                }

                return ModificationResult.builder()
                        .filePath(filePath)
                        .operation(operation)
                        .backupPath(backupPath)
                        .success(false)
                        .errorMessage(e.getMessage())
                        .timestamp(Instant.now())
                        .build();
            }
        });
    }

    private ModificationResult applyPatch(Path filePath, String diff, String backupPath) throws IOException {
        String originalContent = Files.readString(filePath);
        String patchedContent = applyUnifiedDiff(originalContent, diff);

        Files.writeString(filePath, patchedContent);

        int[] stats = calculateDiffStats(originalContent, patchedContent);

        return ModificationResult.builder()
                .filePath(filePath.toString())
                .operation("patch")
                .backupPath(backupPath)
                .linesAdded(stats[0])
                .linesRemoved(stats[1])
                .linesModified(stats[2])
                .checksum(calculateChecksum(patchedContent))
                .timestamp(Instant.now())
                .success(true)
                .build();
    }

    private ModificationResult applyOverwrite(Path filePath, String content, String backupPath) throws IOException {
        String originalContent = Files.readString(filePath);

        Files.writeString(filePath, content);

        int[] stats = calculateDiffStats(originalContent, content);

        return ModificationResult.builder()
                .filePath(filePath.toString())
                .operation("overwrite")
                .backupPath(backupPath)
                .linesAdded(stats[0])
                .linesRemoved(stats[1])
                .linesModified(stats[2])
                .checksum(calculateChecksum(content))
                .timestamp(Instant.now())
                .success(true)
                .build();
    }

    private ModificationResult applyAppend(Path filePath, String content, String backupPath) throws IOException {
        String originalContent = Files.readString(filePath);
        String newContent = originalContent + "\n" + content;

        Files.writeString(filePath, newContent);

        return ModificationResult.builder()
                .filePath(filePath.toString())
                .operation("append")
                .backupPath(backupPath)
                .linesAdded(countLines(content))
                .linesRemoved(0)
                .linesModified(0)
                .checksum(calculateChecksum(newContent))
                .timestamp(Instant.now())
                .success(true)
                .build();
    }

    private ModificationResult applyPrepend(Path filePath, String content, String backupPath) throws IOException {
        String originalContent = Files.readString(filePath);
        String newContent = content + "\n" + originalContent;

        Files.writeString(filePath, newContent);

        return ModificationResult.builder()
                .filePath(filePath.toString())
                .operation("prepend")
                .backupPath(backupPath)
                .linesAdded(countLines(content))
                .linesRemoved(0)
                .linesModified(0)
                .checksum(calculateChecksum(newContent))
                .timestamp(Instant.now())
                .success(true)
                .build();
    }

    private String applyUnifiedDiff(String original, String diff) {
        // Упрощённая реализация применения unified diff
        // В реальности использовали бы библиотеку типа java-diff-utils

        StringBuilder result = new StringBuilder(original);
        String[] lines = diff.split("\n");

        for (String line : lines) {
            if (line.startsWith("+") && !line.startsWith("++")) {
                result.append(line.substring(1)).append("\n");
            }
            // Пропускаем удалённые строки (начинаются с -)
            // Пропускаем контекстные строки (начинаются с пробела)
        }

        return result.toString();
    }

    private int[] calculateDiffStats(String original, String modified) {
        String[] originalLines = original.split("\n");
        String[] modifiedLines = modified.split("\n");

        int added = Math.max(0, modifiedLines.length - originalLines.length);
        int removed = Math.max(0, originalLines.length - modifiedLines.length);
        int modified_count = Math.min(originalLines.length, modifiedLines.length);

        // Подсчёт реально изменённых строк
        int actuallyModified = 0;
        for (int i = 0; i < Math.min(originalLines.length, modifiedLines.length); i++) {
            if (!originalLines[i].equals(modifiedLines[i])) {
                actuallyModified++;
            }
        }

        return new int[]{added, removed, actuallyModified};
    }

    private int countLines(String content) {
        if (content == null || content.isEmpty()) return 0;
        return content.split("\n").length;
    }

    private String calculateChecksum(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(content.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString().substring(0, 16);
        } catch (Exception e) {
            return "unknown";
        }
    }

    private Path resolvePath(String filePath) {
        AgentSafePathValidator.SafePathDecision decision = safePathValidator.resolveUnderRoot(
                Paths.get(projectBasePath),
                filePath,
                "patchFilePath"
        );
        decision.requireAccepted();
        return Path.of(decision.normalized());
    }

    private String createBackup(Path filePath) {
        try {
            Path backupPath = Paths.get(backupDir);
            Files.createDirectories(backupPath);

            String timestamp = Instant.now().toString().replace(":", "-");
            String backupFileName = filePath.getFileName().toString() + "." + timestamp + ".bak";
            Path backupFile = backupPath.resolve(backupFileName);

            Files.copy(filePath, backupFile, StandardCopyOption.REPLACE_EXISTING);

            log.info("Создан backup: {}", backupFile);
            return backupFile.toString();

        } catch (IOException e) {
            log.error("Не удалось создать backup: {}", e.getMessage());
            return null;
        }
    }

    private void restoreBackup(Path filePath, String backupPath) {
        try {
            if (backupPath != null) {
                Files.copy(Paths.get(backupPath), filePath, StandardCopyOption.REPLACE_EXISTING);
                log.info("Восстановлен из backup: {}", backupPath);
            }
        } catch (IOException e) {
            log.error("Не удалось восстановить из backup: {}", e.getMessage());
        }
    }
}
