package com.svedentsov.qa.agent.accessibility.tools;

import com.svedentsov.qa.agent.accessibility.model.AccessibilityViolation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class AccessibilityScannerService {

    private static final Pattern IMG_TAG = Pattern.compile("<img\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern BUTTON_TAG = Pattern.compile("<button\\b([^>]*)>(.*?)</button>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*>", Pattern.CASE_INSENSITIVE);

    public List<AccessibilityViolation> scan(String htmlContent) {
        log.info("Запуск локального сканера доступности...");
        if (htmlContent == null || htmlContent.isBlank()) {
            return List.of();
        }

        List<AccessibilityViolation> violations = new ArrayList<>();
        findImagesWithoutAlt(htmlContent, violations);
        findEmptyButtons(htmlContent, violations);
        findInputsWithoutAccessibleName(htmlContent, violations);
        return List.copyOf(violations);
    }

    private void findImagesWithoutAlt(String htmlContent, List<AccessibilityViolation> violations) {
        Matcher matcher = IMG_TAG.matcher(htmlContent);
        while (matcher.find()) {
            String tag = matcher.group();
            if (!hasNonBlankAttribute(tag, "alt")) {
                violations.add(new AccessibilityViolation(
                        "image-alt",
                        "critical",
                        "Изображение должно иметь непустой альтернативный текст.",
                        "https://dequeuniversity.com/rules/axe/4.4/image-alt",
                        List.of(compactNode(tag))
                ));
            }
        }
    }

    private void findEmptyButtons(String htmlContent, List<AccessibilityViolation> violations) {
        Matcher matcher = BUTTON_TAG.matcher(htmlContent);
        while (matcher.find()) {
            String attributes = matcher.group(1);
            String body = matcher.group(2);
            String openingTag = "<button" + attributes + ">";
            if (visibleText(body).isBlank()
                    && !hasNonBlankAttribute(openingTag, "aria-label")
                    && !hasNonBlankAttribute(openingTag, "aria-labelledby")
                    && !hasNonBlankAttribute(openingTag, "title")) {
                violations.add(new AccessibilityViolation(
                        "button-name",
                        "critical",
                        "Кнопка должна иметь видимый текст или доступное имя.",
                        "https://dequeuniversity.com/rules/axe/4.4/button-name",
                        List.of(compactNode(matcher.group()))
                ));
            }
        }
    }

    private void findInputsWithoutAccessibleName(String htmlContent, List<AccessibilityViolation> violations) {
        Matcher matcher = INPUT_TAG.matcher(htmlContent);
        while (matcher.find()) {
            String tag = matcher.group();
            String type = attributeValue(tag, "type").orElse("").toLowerCase(Locale.ROOT);
            if ("hidden".equals(type) || "submit".equals(type) || "button".equals(type)) {
                continue;
            }

            Optional<String> id = attributeValue(tag, "id").filter(value -> !value.isBlank());
            boolean hasLabelFor = id.map(value -> hasLabelFor(htmlContent, value)).orElse(false);
            if (!hasLabelFor
                    && !hasNonBlankAttribute(tag, "aria-label")
                    && !hasNonBlankAttribute(tag, "aria-labelledby")
                    && !hasNonBlankAttribute(tag, "title")) {
                violations.add(new AccessibilityViolation(
                        "label",
                        "serious",
                        "Поле ввода должно иметь связанную метку или доступное имя.",
                        "https://dequeuniversity.com/rules/axe/4.4/label",
                        List.of(compactNode(tag))
                ));
            }
        }
    }

    private boolean hasLabelFor(String htmlContent, String id) {
        String quotedId = Pattern.quote(id);
        Pattern labelPattern = Pattern.compile("<label\\b[^>]*\\bfor\\s*=\\s*(['\"]?)" + quotedId + "\\1[^>]*>",
                Pattern.CASE_INSENSITIVE);
        return labelPattern.matcher(htmlContent).find();
    }

    private boolean hasNonBlankAttribute(String tag, String attributeName) {
        return attributeValue(tag, attributeName)
                .map(value -> !value.isBlank())
                .orElse(false);
    }

    private Optional<String> attributeValue(String tag, String attributeName) {
        Pattern attributePattern = Pattern.compile("\\b" + Pattern.quote(attributeName)
                + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", Pattern.CASE_INSENSITIVE);
        Matcher matcher = attributePattern.matcher(tag);
        if (!matcher.find()) {
            return Optional.empty();
        }
        for (int i = 2; i <= 4; i++) {
            String value = matcher.group(i);
            if (value != null) {
                return Optional.of(value.trim());
            }
        }
        return Optional.empty();
    }

    private String visibleText(String html) {
        return html
                .replaceAll("(?is)<script\\b.*?</script>", "")
                .replaceAll("(?is)<style\\b.*?</style>", "")
                .replaceAll("(?is)<[^>]+>", "")
                .replace("&nbsp;", " ")
                .trim();
    }

    private String compactNode(String node) {
        return node.replaceAll("\\s+", " ").trim();
    }
}
