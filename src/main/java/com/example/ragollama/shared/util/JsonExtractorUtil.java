package com.example.ragollama.shared.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class JsonExtractorUtil {

    @Qualifier("permissiveObjectMapper")
    private final ObjectMapper permissiveMapper;

    public String extractJsonBlock(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }

        String sanitized = sanitizeRawLlmOutput(text);

        String fromMarkdown = extractFromMarkdown(sanitized);
        if (!fromMarkdown.isEmpty() && isValidJson(fromMarkdown)) {
            return fromMarkdown;
        }

        List<String> candidates = extractAllByBalancingBrackets(sanitized);
        for (String candidate : candidates) {
            if (isValidJson(candidate)) {
                return candidate;
            }
        }

        return "";
    }

    private String sanitizeRawLlmOutput(String text) {
        return text.replaceAll("(?i)json\\s*\\n", "")
                .replaceAll(",\\s*]", "]")
                .replaceAll(",\\s*}", "}")
                .trim();
    }

    private String extractFromMarkdown(String text) {
        String jsonBlock = StringUtils.substringBetween(text, "```json", "```");
        if (jsonBlock != null) return jsonBlock.trim();

        jsonBlock = StringUtils.substringBetween(text, "```", "```");
        if (jsonBlock != null) {
            String trimmed = jsonBlock.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed;
        }
        return "";
    }

    private List<String> extractAllByBalancingBrackets(String text) {
        List<String> result = new ArrayList<>();
        char[] chars = text.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] == '{' || chars[i] == '[') {
                String candidate = extractByBalancingFromIndex(text, i);
                if (!candidate.isEmpty()) {
                    result.add(candidate);
                    i += candidate.length() - 1;
                }
            }
        }
        return result;
    }

    private String extractByBalancingFromIndex(String text, int start) {
        char open = text.charAt(start);
        char close = open == '{' ? '}' : ']';
        int balance = 1;
        for (int i = start + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == open) balance++;
            else if (c == close) balance--;
            if (balance == 0) return text.substring(start, i + 1).trim();
        }
        return "";
    }

    private boolean isValidJson(String json) {
        try {
            permissiveMapper.readTree(json);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
