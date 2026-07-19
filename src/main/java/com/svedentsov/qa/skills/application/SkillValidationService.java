package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillFileRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SkillValidationService {

    public static final int MAX_SKILL_MD_BYTES = 1_000_000;
    public static final int MAX_FILE_BYTES = 1_000_000;
    public static final int MAX_BUNDLE_BYTES = 5_000_000;
    public static final int MAX_FILES = 100;

    private static final Pattern FRONT_MATTER = Pattern.compile("\\A---\\R(?<body>.*?)\\R---", Pattern.DOTALL);
    private static final Pattern FRONT_MATTER_VALUE = Pattern.compile("(?im)^%s\\s*:\\s*(.+)$");
    private final AssistantSafePathPolicy safePathValidator = new AssistantSafePathPolicy();

    public SkillValidation validateSkillMd(String skillMd) {
        List<String> warnings = new ArrayList<>();
        String content = safe(skillMd);
        if (content.isBlank()) {
            return new SkillValidation("invalid", List.of("Файл SKILL.md обязателен."));
        }
        if (content.getBytes(StandardCharsets.UTF_8).length > MAX_SKILL_MD_BYTES) {
            return new SkillValidation("invalid", List.of("Файл SKILL.md превышает 1 МБ."));
        }
        String lowered = content.toLowerCase(Locale.ROOT);
        if (lowered.contains("<script") || lowered.contains("javascript:")) {
            return new SkillValidation("invalid", List.of("Файл SKILL.md содержит небезопасный HTML или ссылки на скрипты."));
        }
        if (frontMatterValue(content, "description").isBlank()
                && !Pattern.compile("(?im)^#{1,3}\\s+when\\s+to\\s+use\\b").matcher(content).find()) {
            warnings.add("Добавьте описание или раздел с условиями применения, чтобы агенты понимали, когда использовать этот навык.");
        }
        if (content.length() > 50_000) {
            warnings.add("Файл SKILL.md большой и может быть усечен в промптах.");
        }
        return warnings.isEmpty()
                ? new SkillValidation("valid", List.of())
                : new SkillValidation("warning", List.copyOf(warnings));
    }

    public ParsedSkillMetadata parseMetadata(String skillMd, String fallbackName) {
        String name = firstNonBlank(
                frontMatterValue(skillMd, "name"),
                firstMarkdownHeading(skillMd),
                fallbackName,
                "Imported skill"
        );
        String description = frontMatterValue(skillMd, "description");
        String version = frontMatterValue(skillMd, "version");
        return new ParsedSkillMetadata(name, description, version, slugify(name));
    }

    public String slugify(String value) {
        String normalized = Normalizer.normalize(safe(value), Normalizer.Form.NFKC)
                .trim()
                .toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder();
        boolean previousDash = false;
        for (int index = 0; index < normalized.length(); index++) {
            char character = normalized.charAt(index);
            boolean allowed = Character.isLetterOrDigit(character) || character == '_' || character == '-';
            if (allowed) {
                builder.append(character);
                previousDash = false;
            } else if (!previousDash && builder.length() > 0) {
                builder.append('-');
                previousDash = true;
            }
            if (builder.length() >= 120) {
                break;
            }
        }
        String slug = builder.toString().replaceAll("^-+|-+$", "");
        return slug.isBlank() ? "skill" : slug;
    }

    public void validateFiles(List<SkillFileRequest> files) {
        if (files == null || files.isEmpty()) {
            return;
        }
        if (files.size() > MAX_FILES) {
            throw badRequest("Слишком много вспомогательных файлов. Максимум: " + MAX_FILES + ".");
        }
        long totalBytes = 0;
        for (SkillFileRequest file : files) {
            if (file == null) {
                continue;
            }
            validatePath(file.path());
            String content = safe(file.contentText());
            int size = content.getBytes(StandardCharsets.UTF_8).length;
            if (size > MAX_FILE_BYTES) {
                throw badRequest("Вспомогательный файл '%s' превышает 1 МБ.".formatted(file.path()));
            }
            totalBytes += size;
            if (totalBytes > MAX_BUNDLE_BYTES) {
                throw badRequest("Пакет навыка превышает 5 МБ.");
            }
            if (Boolean.TRUE.equals(file.executable())) {
                throw badRequest("Исполняемые вспомогательные файлы недопустимы в MVP.");
            }
        }
    }

    public String validatePath(String path) {
        String normalized = safe(path);
        if (normalized.contains("\\")) {
            throw badRequest("Небезопасный путь вспомогательного файла: " + path);
        }
        AssistantSafePathPolicy.SafePathDecision decision =
                safePathValidator.normalizeArchiveMember(normalized, "supportingFilePath");
        if (!decision.accepted()) {
            throw badRequest("Небезопасный путь вспомогательного файла: " + path);
        }
        return decision.normalized();
    }

    public String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(safe(content).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }

    private String frontMatterValue(String content, String key) {
        Matcher frontMatter = FRONT_MATTER.matcher(safe(content));
        String source = frontMatter.find() ? frontMatter.group("body") : safe(content);
        Matcher matcher = Pattern.compile(FRONT_MATTER_VALUE.pattern().formatted(Pattern.quote(key))).matcher(source);
        return matcher.find() ? stripQuotes(matcher.group(1).trim()) : "";
    }

    private String firstMarkdownHeading(String content) {
        Matcher matcher = Pattern.compile("(?m)^#\\s+(.+)$").matcher(safe(content));
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private String stripQuotes(String value) {
        if ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'"))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            String normalized = safe(value);
            if (!normalized.isBlank()) {
                return normalized;
            }
        }
        return "";
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    public record SkillValidation(String status, List<String> messages) {
        public boolean invalid() {
            return "invalid".equals(status);
        }
    }

    public record ParsedSkillMetadata(String name, String description, String version, String slug) {
    }
}
