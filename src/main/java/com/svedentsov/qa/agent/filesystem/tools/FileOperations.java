package com.svedentsov.qa.agent.filesystem.tools;

import com.svedentsov.qa.agent.filesystem.model.FileSystemResult;
import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Безопасные операции с файловой системой.
 * Ограничены директорией проекта.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileOperations {

    private final AssistantSafePathPolicy safePathValidator;

    @Value("${app.project.base-path:./}")
    private String projectBasePath;

    /**
     * Выполняет операцию с файлом.
     */
    public Mono<FileSystemResult> execute(String operation, String path, String content,
                                          String source, String destination, boolean recursive) {
        log.warn("FileOperations: {} {}", operation, path);

        return Mono.fromCallable(() -> {
            Path resolvedPath = resolveSafePath(path);

            switch (operation.toLowerCase()) {
                case "read":
                    return readFile(resolvedPath);
                case "write":
                    return writeFile(resolvedPath, content);
                case "append":
                    return appendFile(resolvedPath, content);
                case "delete":
                    return deleteFile(resolvedPath, recursive);
                case "list":
                    return listDirectory(resolvedPath);
                case "exists":
                    return checkExists(resolvedPath);
                case "mkdir":
                    return createDirectory(resolvedPath);
                case "copy":
                    return copyFile(resolveSafePath(source), resolveSafePath(destination));
                case "move":
                    return moveFile(resolveSafePath(source), resolveSafePath(destination));
                case "info":
                    return getFileInfo(resolvedPath);
                default:
                    return FileSystemResult.builder()
                            .operation(operation)
                            .path(path)
                            .success(false)
                            .message("Неизвестная операция: " + operation)
                            .build();
            }
        });
    }

    private FileSystemResult readFile(Path path) {
        if (!Files.exists(path)) {
            return FileSystemResult.builder()
                    .operation("read")
                    .path(path.toString())
                    .success(false)
                    .message("Файл не найден")
                    .exists(false)
                    .build();
        }

        if (Files.isDirectory(path)) {
            return FileSystemResult.builder()
                    .operation("read")
                    .path(path.toString())
                    .success(false)
                    .message("Путь является директорией, используйте 'list'")
                    .exists(true)
                    .isDirectory(true)
                    .build();
        }

        try {
            String content = Files.readString(path);
            return FileSystemResult.builder()
                    .operation("read")
                    .path(path.toString())
                    .success(true)
                    .message("Файл прочитан")
                    .exists(true)
                    .isDirectory(false)
                    .size(content.length())
                    .content(content)
                    .lastModified(getLastModified(path))
                    .mimeType(detectMimeType(path))
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("read")
                    .path(path.toString())
                    .success(false)
                    .message("Ошибка чтения: " + e.getMessage())
                    .build();
        }
    }

    private FileSystemResult writeFile(Path path, String content) {
        try {
            // Создаём родительские директории если нужно
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }

            Files.writeString(path, content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

            return FileSystemResult.builder()
                    .operation("write")
                    .path(path.toString())
                    .success(true)
                    .message("Файл записан")
                    .exists(true)
                    .isDirectory(false)
                    .size(content.length())
                    .lastModified(getLastModified(path))
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("write")
                    .path(path.toString())
                    .success(false)
                    .message("Ошибка записи: " + e.getMessage())
                    .build();
        }
    }

    private FileSystemResult appendFile(Path path, String content) {
        try {
            if (!Files.exists(path)) {
                return FileSystemResult.builder()
                        .operation("append")
                        .path(path.toString())
                        .success(false)
                        .message("Файл не найден")
                        .exists(false)
                        .build();
            }

            Files.writeString(path, content, StandardOpenOption.APPEND);

            return FileSystemResult.builder()
                    .operation("append")
                    .path(path.toString())
                    .success(true)
                    .message("Данные добавлены")
                    .exists(true)
                    .isDirectory(false)
                    .size(Files.size(path))
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("append")
                    .path(path.toString())
                    .success(false)
                    .message("Ошибка добавления: " + e.getMessage())
                    .build();
        }
    }

    private FileSystemResult deleteFile(Path path, boolean recursive) {
        if (!Files.exists(path)) {
            return FileSystemResult.builder()
                    .operation("delete")
                    .path(path.toString())
                    .success(false)
                    .message("Файл не найден")
                    .exists(false)
                    .build();
        }

        try {
            if (Files.isDirectory(path)) {
                if (recursive) {
                    Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                            Files.delete(file);
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                            Files.delete(dir);
                            return FileVisitResult.CONTINUE;
                        }
                    });
                } else {
                    Files.delete(path);
                }
            } else {
                Files.delete(path);
            }

            return FileSystemResult.builder()
                    .operation("delete")
                    .path(path.toString())
                    .success(true)
                    .message("Удалено успешно")
                    .exists(false)
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("delete")
                    .path(path.toString())
                    .success(false)
                    .message("Ошибка удаления: " + e.getMessage())
                    .exists(true)
                    .build();
        }
    }

    private FileSystemResult listDirectory(Path path) {
        if (!Files.exists(path)) {
            return FileSystemResult.builder()
                    .operation("list")
                    .path(path.toString())
                    .success(false)
                    .message("Директория не найдена")
                    .exists(false)
                    .build();
        }

        if (!Files.isDirectory(path)) {
            return FileSystemResult.builder()
                    .operation("list")
                    .path(path.toString())
                    .success(false)
                    .message("Путь не является директорией")
                    .exists(true)
                    .isDirectory(false)
                    .build();
        }

        try (Stream<Path> stream = Files.list(path)) {
            List<String> children = stream
                    .map(p -> p.getFileName().toString())
                    .collect(Collectors.toList());

            return FileSystemResult.builder()
                    .operation("list")
                    .path(path.toString())
                    .success(true)
                    .message("Найдено " + children.size() + " элементов")
                    .exists(true)
                    .isDirectory(true)
                    .children(children)
                    .size(children.size())
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("list")
                    .path(path.toString())
                    .success(false)
                    .message("Ошибка чтения директории: " + e.getMessage())
                    .build();
        }
    }

    private FileSystemResult checkExists(Path path) {
        boolean exists = Files.exists(path);
        boolean isDir = Files.isDirectory(path);

        return FileSystemResult.builder()
                .operation("exists")
                .path(path.toString())
                .success(true)
                .message(exists ? (isDir ? "Директория существует" : "Файл существует") : "Не найдено")
                .exists(exists)
                .isDirectory(isDir)
                .build();
    }

    private FileSystemResult createDirectory(Path path) {
        try {
            Files.createDirectories(path);

            return FileSystemResult.builder()
                    .operation("mkdir")
                    .path(path.toString())
                    .success(true)
                    .message("Директория создана")
                    .exists(true)
                    .isDirectory(true)
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("mkdir")
                    .path(path.toString())
                    .success(false)
                    .message("Ошибка создания директории: " + e.getMessage())
                    .build();
        }
    }

    private FileSystemResult copyFile(Path source, Path destination) {
        if (source == null || destination == null) {
            return FileSystemResult.builder()
                    .operation("copy")
                    .success(false)
                    .message("Не указан источник или назначение")
                    .build();
        }

        try {
            if (destination.getParent() != null) {
                Files.createDirectories(destination.getParent());
            }

            Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);

            return FileSystemResult.builder()
                    .operation("copy")
                    .path(destination.toString())
                    .success(true)
                    .message("Скопировано из " + source)
                    .exists(true)
                    .size(Files.size(destination))
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("copy")
                    .path(destination.toString())
                    .success(false)
                    .message("Ошибка копирования: " + e.getMessage())
                    .build();
        }
    }

    private FileSystemResult moveFile(Path source, Path destination) {
        if (source == null || destination == null) {
            return FileSystemResult.builder()
                    .operation("move")
                    .success(false)
                    .message("Не указан источник или назначение")
                    .build();
        }

        try {
            if (destination.getParent() != null) {
                Files.createDirectories(destination.getParent());
            }

            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);

            return FileSystemResult.builder()
                    .operation("move")
                    .path(destination.toString())
                    .success(true)
                    .message("Перемещено из " + source)
                    .exists(true)
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("move")
                    .path(destination.toString())
                    .success(false)
                    .message("Ошибка перемещения: " + e.getMessage())
                    .build();
        }
    }

    private FileSystemResult getFileInfo(Path path) {
        if (!Files.exists(path)) {
            return FileSystemResult.builder()
                    .operation("info")
                    .path(path.toString())
                    .success(false)
                    .message("Файл не найден")
                    .exists(false)
                    .build();
        }

        try {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);

            return FileSystemResult.builder()
                    .operation("info")
                    .path(path.toString())
                    .success(true)
                    .message("Информация получена")
                    .exists(true)
                    .isDirectory(attrs.isDirectory())
                    .size(attrs.size())
                    .lastModified(attrs.lastModifiedTime().toInstant())
                    .mimeType(detectMimeType(path))
                    .build();
        } catch (IOException e) {
            return FileSystemResult.builder()
                    .operation("info")
                    .path(path.toString())
                    .success(false)
                    .message("Ошибка получения информации: " + e.getMessage())
                    .build();
        }
    }

    private Path resolveSafePath(String path) {
        Path root = Paths.get(projectBasePath).toAbsolutePath().normalize();
        if (path == null || path.isEmpty()) {
            ensureNoLinkEscape(root, root);
            return root;
        }

        AssistantSafePathPolicy.SafePathDecision decision = safePathValidator.resolveUnderRoot(
                root,
                path,
                "fileSystemPath"
        );
        decision.requireAccepted();
        Path candidate = Path.of(decision.normalized());
        ensureNoLinkEscape(root, candidate);
        return candidate;
    }

    private void ensureNoLinkEscape(Path root, Path candidate) {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Корневой каталог файлового агента не существует");
        }
        try {
            if (Files.isSymbolicLink(root)) {
                throw unsafeLink();
            }
            Path realRoot = root.toRealPath();
            Path current = root;
            for (Path segment : root.relativize(candidate)) {
                current = current.resolve(segment);
                if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (Files.isSymbolicLink(current) || !current.toRealPath().startsWith(realRoot)) {
                    throw unsafeLink();
                }
            }
        } catch (IOException error) {
            throw new IllegalArgumentException(
                    "Небезопасное значение поля fileSystemPath: путь не удалось проверить.",
                    error
            );
        }
    }

    private IllegalArgumentException unsafeLink() {
        return new IllegalArgumentException(
                "Небезопасное значение поля fileSystemPath: символические ссылки и выход из корневого каталога запрещены."
        );
    }

    private Instant getLastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant();
        } catch (IOException e) {
            return null;
        }
    }

    private String detectMimeType(Path path) {
        try {
            return Files.probeContentType(path);
        } catch (IOException e) {
            String name = path.getFileName().toString().toLowerCase();
            if (name.endsWith(".java")) return "text/x-java-source";
            if (name.endsWith(".xml")) return "application/xml";
            if (name.endsWith(".json")) return "application/json";
            if (name.endsWith(".yml") || name.endsWith(".yaml")) return "application/x-yaml";
            if (name.endsWith(".md")) return "text/markdown";
            if (name.endsWith(".txt")) return "text/plain";
            return "application/octet-stream";
        }
    }
}
