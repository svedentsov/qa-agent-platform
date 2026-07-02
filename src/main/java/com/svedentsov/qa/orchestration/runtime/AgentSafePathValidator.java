package com.svedentsov.qa.orchestration.runtime;

import org.springframework.stereotype.Service;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Валидирует имена и пути, которые агентский runtime может получить из пользовательского запроса,
 * вебхука, полезной нагрузки доски задач или контекста подтверждения.
 *
 * <p>Класс не открывает файлы сам: он только принимает или отклоняет значение, нормализуя путь
 * относительно заранее разрешенного root. Все операции записи/чтения должны использовать
 * {@link SafePathDecision#requireAccepted()} перед побочным эффектом.</p>
 */
@Service
public class AgentSafePathValidator {

    private static final Pattern WINDOWS_DRIVE = Pattern.compile("^[A-Za-z]:[\\\\/]?.*");
    private static final Pattern RESERVED_WINDOWS_NAME = Pattern.compile(
            "(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?$"
    );
    private static final Pattern SAFE_NAME = Pattern.compile("^[A-Za-z0-9._-]{1,120}$");

    public SafePathDecision validateName(String value, String fieldName) {
        String normalized = normalize(value);
        String field = normalize(fieldName).isBlank() ? "name" : fieldName.trim();
        if (normalized.isBlank()) {
            return SafePathDecision.rejected(field, value, "blank");
        }
        if (!SAFE_NAME.matcher(normalized).matches()) {
            return SafePathDecision.rejected(field, value, "unsupported-characters");
        }
        if (".".equals(normalized) || "..".equals(normalized)) {
            return SafePathDecision.rejected(field, value, "dot-segment");
        }
        if (RESERVED_WINDOWS_NAME.matcher(normalized).matches()) {
            return SafePathDecision.rejected(field, value, "reserved-name");
        }
        if (hasUnsafePathSyntax(normalized)) {
            return SafePathDecision.rejected(field, value, "path-syntax");
        }
        return SafePathDecision.accepted(field, normalized, normalized);
    }

    public SafePathDecision resolveUnderRoot(Path root, String value, String fieldName) {
        String normalized = normalize(value);
        String field = normalize(fieldName).isBlank() ? "path" : fieldName.trim();
        if (root == null) {
            return SafePathDecision.rejected(field, value, "missing-root");
        }
        if (normalized.isBlank()) {
            return SafePathDecision.rejected(field, value, "blank");
        }
        if (hasUnsafePathSyntax(normalized)) {
            return SafePathDecision.rejected(field, value, "path-syntax");
        }
        try {
            Path normalizedRoot = root.toAbsolutePath().normalize();
            Path rawPath = Path.of(normalized);
            if (rawPath.isAbsolute()) {
                return SafePathDecision.rejected(field, value, "absolute-path");
            }
            Path candidate = normalizedRoot.resolve(rawPath).normalize();
            if (!candidate.startsWith(normalizedRoot)) {
                return SafePathDecision.rejected(field, value, "outside-root");
            }
            if (hasUnsafeSegments(rawPath)) {
                return SafePathDecision.rejected(field, value, "dot-segment");
            }
            return SafePathDecision.accepted(field, normalized, candidate.toString());
        } catch (InvalidPathException ex) {
            return SafePathDecision.rejected(field, value, "invalid-path");
        }
    }

    public SafePathDecision normalizeArchiveMember(String value, String fieldName) {
        String normalized = normalize(value);
        String field = normalize(fieldName).isBlank() ? "archiveMember" : fieldName.trim();
        if (normalized.isBlank()) {
            return SafePathDecision.rejected(field, value, "blank");
        }
        if (hasUnsafePathSyntax(normalized) || normalized.startsWith("/") || normalized.startsWith("\\")) {
            return SafePathDecision.rejected(field, value, "path-syntax");
        }
        if (normalized.contains("\\")) {
            return SafePathDecision.rejected(field, value, "backslash");
        }
        List<String> segments = List.of(normalized.split("/"));
        if (segments.stream().anyMatch(segment -> segment.isBlank() || ".".equals(segment) || "..".equals(segment))) {
            return SafePathDecision.rejected(field, value, "dot-segment");
        }
        if (segments.stream().anyMatch(segment -> RESERVED_WINDOWS_NAME.matcher(segment).matches())) {
            return SafePathDecision.rejected(field, value, "reserved-name");
        }
        return SafePathDecision.accepted(field, normalized, String.join("/", segments));
    }

    private boolean hasUnsafePathSyntax(String value) {
        String normalized = normalize(value);
        return normalized.contains("\0")
                || normalized.contains(":")
                || normalized.startsWith("~")
                || normalized.startsWith("//")
                || normalized.startsWith("\\\\")
                || WINDOWS_DRIVE.matcher(normalized).matches();
    }

    private boolean hasUnsafeSegments(Path path) {
        for (Path segment : path) {
            String text = segment.toString();
            if (".".equals(text) || "..".equals(text) || text.isBlank()) {
                return true;
            }
            if (RESERVED_WINDOWS_NAME.matcher(text.toUpperCase(Locale.ROOT)).matches()) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * Результат проверки одного path/name значения.
     *
     * <p>Поле {@code reason} остается коротким машинно-читаемым кодом для trace и тестов,
     * а исключение из {@link #requireAccepted()} содержит русский текст для UI/логов.</p>
     */
    public record SafePathDecision(
            boolean accepted,
            String field,
            String original,
            String normalized,
            String reason
    ) {
        public static SafePathDecision accepted(String field, String original, String normalized) {
            return new SafePathDecision(true, field, original, normalized, "accepted");
        }

        public static SafePathDecision rejected(String field, String original, String reason) {
            return new SafePathDecision(false, field, original == null ? "" : original, "", reason);
        }

        public void requireAccepted() {
            if (!accepted) {
                throw new IllegalArgumentException("Небезопасное значение поля " + field + ": " + reasonMessage(reason) + ".");
            }
        }

        private static String reasonMessage(String reason) {
            return switch (reason) {
                case "blank" -> "значение пустое";
                case "unsupported-characters" -> "используются неподдерживаемые символы";
                case "dot-segment" -> "запрещены сегменты . или ..";
                case "reserved-name" -> "используется зарезервированное имя Windows";
                case "path-syntax" -> "значение похоже на небезопасный путь";
                case "missing-root" -> "не задан корневой каталог";
                case "absolute-path" -> "абсолютный путь запрещен";
                case "outside-root" -> "путь выходит за пределы корневого каталога";
                case "invalid-path" -> "путь не удалось разобрать";
                case "backslash" -> "обратная косая черта запрещена";
                default -> "значение отклонено";
            };
        }
    }
}
