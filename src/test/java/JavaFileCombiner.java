import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class JavaFileCombiner {

    /**
     * Удаляет файл или директорию со всем содержимым.
     */
    private void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        // Если это директория, проходим по всем вложенным файлам и удаляем их
        if (Files.isDirectory(path)) {
            try (Stream<Path> walk = Files.walk(path)) {
                walk.sorted(Comparator.reverseOrder()) // Сначала удаляем содержимое, потом саму папку
                        .forEach(p -> {
                            try {
                                Files.delete(p);
                            } catch (IOException e) {
                                System.err.println("Ошибка при удалении: " + p + " - " + e.getMessage());
                            }
                        });
            }
        } else {
            Files.delete(path);
        }
        System.out.println("Удалено: " + path);
    }

    /**
     * Объединяет содержимое всех текстовых файлов из указанной исходной директории
     */
    public void combineFiles(String sourceDirPath, String outputFilePath, List<String> exclusions, Set<String> allowedExtensions) throws IOException {
        Path startPath = Paths.get(sourceDirPath);
        Path outputFile = Paths.get(outputFilePath);
        Path absoluteOutputFile = outputFile.toAbsolutePath().normalize();

        if (!Files.isDirectory(startPath)) {
            throw new IllegalArgumentException("Указанный путь не существует или не является директорией: " + sourceDirPath);
        }

        // --- БЛОК ОЧИСТКИ ПЕРЕД СБОРОМ ---
        System.out.println("Выполняется предварительная очистка...");
        List<String> pathsToDelete = Arrays.asList(
                "src/main/resources/frontend/node_modules",
                "src/main/resources/static/assets",
                "src/main/resources/frontend/package-lock.json"
        );

        for (String relativePath : pathsToDelete) {
            deleteRecursively(startPath.resolve(relativePath));
        }
        // --------------------------------

        Path outputParentDir = absoluteOutputFile.getParent();
        if (outputParentDir != null && !Files.exists(outputParentDir)) {
            Files.createDirectories(outputParentDir);
        }

        List<Path> exclusionPaths = exclusions.stream()
                .map(Paths::get)
                .collect(Collectors.toList());

        try (BufferedWriter writer = Files.newBufferedWriter(absoluteOutputFile, StandardCharsets.UTF_8)) {
            try (Stream<Path> paths = Files.walk(startPath)) {
                paths
                        .filter(Files::isRegularFile)
                        .filter(path -> {
                            Path normalizedPath = path.normalize();
                            if (normalizedPath.toAbsolutePath().normalize().equals(absoluteOutputFile)) {
                                return false;
                            }
                            for (Path exclusion : exclusionPaths) {
                                if (normalizedPath.startsWith(startPath.resolve(exclusion).normalize())) {
                                    return false;
                                }
                            }
                            return true;
                        })
                        .filter(path -> {
                            String fileName = path.getFileName().toString().toLowerCase();
                            int lastDot = fileName.lastIndexOf('.');
                            if (lastDot <= 0) {
                                return allowedExtensions.contains(fileName);
                            }
                            String extension = fileName.substring(lastDot);
                            return allowedExtensions.contains(extension);
                        })
                        .forEach(path -> {
                            try {
                                writer.write("// Содержимое файла: " + startPath.relativize(path));
                                writer.newLine();

                                try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                                    String line;
                                    while ((line = reader.readLine()) != null) {
                                        writer.write(line);
                                        writer.newLine();
                                    }
                                }
                                writer.newLine();
                            } catch (MalformedInputException e) {
                                System.err.println("ПРЕДУПРЕЖДЕНИЕ: Пропущен файл с некорректной кодировкой: " + path);
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        });
            }
            System.out.println("Файлы успешно объединены в: " + absoluteOutputFile);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    public static void main(String[] args) {
        JavaFileCombiner combiner = new JavaFileCombiner();
        String sourceDir = ".";
        String outputPath = "build/combined_sources.txt";

        List<String> exclusions = Arrays.asList(
                "allure-results",
                ".gradle",
                ".idea",
                "gradle",
                ".git",
                ".mvn",
                "build",
                "out",
                "target",
                "src/test/java"
        );

        Set<String> allowedExtensions = new HashSet<>(Arrays.asList(
                ".java", ".xml", ".properties", ".sql", ".html", ".css", ".js", ".gradle", ".ftl", ".tsx", ".ts", ".mjs", ".svg",
                ".yml", ".yaml", ".json", ".tmpl", ".md", ".txt", ".sh", ".bat", ".cmd", "dockerfile"
        ));

        try {
            combiner.combineFiles(sourceDir, outputPath, exclusions, allowedExtensions);
        } catch (IOException e) {
            System.err.println("ПРОИЗОШЛА ОШИБКА: " + e.getMessage());
            e.printStackTrace();
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
        }
    }

    private static class UncheckedIOException extends RuntimeException {
        public UncheckedIOException(IOException cause) {
            super(cause);
        }
        @Override
        public synchronized IOException getCause() {
            return (IOException) super.getCause();
        }
    }
}
