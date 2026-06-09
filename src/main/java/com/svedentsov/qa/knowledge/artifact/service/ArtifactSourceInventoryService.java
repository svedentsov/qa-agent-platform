package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.service.ArtifactSourceInventory.SourceSlice;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ArtifactSourceInventoryService {

    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^\\s*(#{1,6})\\s+(.+?)\\s*#*\\s*$");
    private static final Pattern MARKDOWN_TABLE_SEPARATOR = Pattern.compile("^\\s*\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)+\\|?\\s*$");
    private static final Pattern MARKDOWN_TABLE_ROW = Pattern.compile("^\\s*\\|.+\\|\\s*$");
    private static final Pattern LIST_ITEM = Pattern.compile("^\\s*(?:[-*+] |\\d+[.)]\\s+)(.+?)\\s*$");
    private static final Pattern URL = Pattern.compile("(?i)\\bhttps?://[^\\s)\\]}>,]+");
    private static final Pattern API_METHOD_PATH = Pattern.compile("(?iu)\\b(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)\\s+(/[A-Za-z0-9_./{}:\\-?=&%]+)");
    private static final Pattern API_PATH = Pattern.compile("(?iu)(/[A-Za-z0-9_./{}:-]*(?:api|v\\d|credits|requests|conditions)[A-Za-z0-9_./{}:\\-?=&%]*)");
    private static final Pattern CONFIG_KEY_VALUE = Pattern.compile("(?iu)^\\s*([A-Za-z0-9_.:-]{3,120})\\s*[:=]\\s*(.+?)\\s*$");
    private static final Pattern EVENT_CODE = Pattern.compile("\\b[A-Z][A-Z0-9_]{2,}:[A-Z0-9_:-]{3,}\\b");
    private static final Pattern EVENT_TOPIC = Pattern.compile("\\b[A-Z][A-Z0-9_]{2,}(?:\\.[A-Z0-9_:-]{2,}){2,}\\b");
    private static final Pattern PAYLOAD_FIELD = Pattern.compile("(?iu)\\b([A-Za-z_][A-Za-z0-9_.-]{1,80})\\s*[:=]\\s*([A-Za-z0-9_.<>\\[\\]-]{1,80})");
    private static final int CONTEXT_RADIUS = 2;

    public ArtifactSourceInventory build(KnowledgePage page) {
        if (page == null) {
            return ArtifactSourceInventory.empty();
        }
        if (!hasText(page.getContent())) {
            return new ArtifactSourceInventory(
                    page.getId(),
                    page.getSourceFileId(),
                    page.getSourceContentHash(),
                    page.getTitle(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of("SOURCE_PAGE_EMPTY"));
        }
        String[] lines = page.getContent().split("\\R", -1);
        List<SourceSlice> sections = sections(page, lines);
        List<SourceSlice> tables = tables(page, lines);
        List<SourceSlice> listItems = listItems(page, lines);
        List<SourceSlice> links = links(page, lines);
        List<SourceSlice> events = eventSlices(page, lines);
        List<SourceSlice> apis = apiSlices(page, lines);
        List<SourceSlice> configurations = configurationSlices(page, lines);
        List<SourceSlice> citationSnippets = citationSnippets(page, lines);
        List<String> warnings = new ArrayList<>();
        if (sections.isEmpty()) {
            warnings.add("NO_SECTIONS_DETECTED");
        }
        if (tables.isEmpty()) {
            warnings.add("NO_TABLES_DETECTED");
        }
        return new ArtifactSourceInventory(
                page.getId(),
                page.getSourceFileId(),
                page.getSourceContentHash(),
                page.getTitle(),
                sections,
                tables,
                listItems,
                links,
                events,
                apis,
                configurations,
                citationSnippets,
                warnings);
    }

    private List<SourceSlice> sections(KnowledgePage page, String[] lines) {
        List<Heading> headings = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            Matcher matcher = MARKDOWN_HEADING.matcher(lines[i]);
            if (matcher.matches()) {
                String title = clean(matcher.group(2));
                if (hasText(title)) {
                    headings.add(new Heading(i, matcher.group(1).length(), title));
                }
            }
        }
        if (headings.isEmpty()) {
            return List.of(slice(page, "section:0", "SECTION", safeTitle(page), safeTitle(page),
                    String.join("\n", lines), snippet(String.join("\n", lines)), 0.82d, 0,
                    Map.of("level", 1, "startLine", 0, "endLine", Math.max(0, lines.length - 1))));
        }
        List<SourceSlice> result = new ArrayList<>();
        for (int i = 0; i < headings.size(); i++) {
            Heading heading = headings.get(i);
            int endLine = i + 1 < headings.size() ? headings.get(i + 1).lineIndex() : lines.length;
            String content = joinLines(lines, heading.lineIndex(), endLine);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("level", heading.level());
            metadata.put("startLine", heading.lineIndex());
            metadata.put("endLine", Math.max(heading.lineIndex(), endLine - 1));
            metadata.put("signals", signals(content));
            result.add(slice(page, "section:" + i, "SECTION", heading.title(),
                    sourcePath(page, heading.title()), content, lines[heading.lineIndex()].trim(), 0.92d, i, metadata));
        }
        return result;
    }

    private List<SourceSlice> tables(KnowledgePage page, String[] lines) {
        List<SourceSlice> result = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < lines.length - 1; i++) {
            if (!MARKDOWN_TABLE_ROW.matcher(lines[i]).matches()
                    || !MARKDOWN_TABLE_SEPARATOR.matcher(lines[i + 1]).matches()) {
                continue;
            }
            int start = i;
            int end = i + 2;
            while (end < lines.length && MARKDOWN_TABLE_ROW.matcher(lines[end]).matches()) {
                end++;
            }
            List<String> headers = splitMarkdownRow(lines[start]);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("tableHeaders", headers);
            metadata.put("fields", tableColumnNames(lines, start, end, headers));
            metadata.put("rowCount", Math.max(0, end - start - 2));
            metadata.put("startLine", start);
            metadata.put("endLine", end - 1);
            String title = nearestTitle(lines, start, "Table " + (index + 1));
            result.add(slice(page, "table:" + index, "TABLE", title, sourcePath(page, title),
                    joinLines(lines, start, end), lines[start].trim(), 0.9d, index, metadata));
            index++;
            i = end - 1;
        }
        return result;
    }

    private List<String> tableColumnNames(String[] lines, int start, int end, List<String> headers) {
        int columnNameIndex = 0;
        for (int i = 0; i < headers.size(); i++) {
            String header = headers.get(i).toLowerCase(Locale.ROOT);
            if (header.contains("column")
                    || header.contains("field")
                    || header.contains("name")
                    || header.contains("колон")
                    || header.contains("поле")
                    || header.contains("назван")) {
                columnNameIndex = i;
                break;
            }
        }
        List<String> result = new ArrayList<>();
        for (int row = start + 2; row < end; row++) {
            List<String> cells = splitMarkdownRow(lines[row]);
            if (columnNameIndex < cells.size() && hasText(cells.get(columnNameIndex))) {
                result.add(cells.get(columnNameIndex));
            }
        }
        return result.stream().distinct().toList();
    }

    private List<SourceSlice> listItems(KnowledgePage page, String[] lines) {
        List<SourceSlice> result = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < lines.length; i++) {
            Matcher matcher = LIST_ITEM.matcher(lines[i]);
            if (!matcher.matches()) {
                continue;
            }
            String text = clean(matcher.group(1));
            if (!hasText(text)) {
                continue;
            }
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("line", i);
            metadata.put("signals", signals(text));
            result.add(slice(page, "list:" + index, "LIST_ITEM", shortTitle(text), sourcePath(page, nearestTitle(lines, i, "List item")),
                    context(lines, i), text, 0.78d, index, metadata));
            index++;
        }
        return result;
    }

    private List<SourceSlice> links(KnowledgePage page, String[] lines) {
        List<SourceSlice> result = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < lines.length; i++) {
            Matcher matcher = URL.matcher(lines[i]);
            while (matcher.find()) {
                String url = matcher.group();
                Map<String, Object> metadata = new LinkedHashMap<>();
                metadata.put("url", url);
                metadata.put("line", i);
                result.add(slice(page, "link:" + index, "LINK", url, sourcePath(page, nearestTitle(lines, i, "Links")),
                        context(lines, i), url, 0.82d, index, metadata));
                index++;
            }
        }
        return result;
    }

    private List<SourceSlice> eventSlices(KnowledgePage page, String[] lines) {
        List<SourceSlice> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int index = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            List<String> codes = matches(EVENT_CODE, line);
            List<String> topics = matches(EVENT_TOPIC, line);
            boolean marker = containsAny(line, "event", "topic", "payload", "publish", "consume", "businessevent",
                    "kafka", "rabbit", "событ", "топик", "сообщ");
            if (codes.isEmpty() && topics.isEmpty() && !marker) {
                continue;
            }
            String key = !codes.isEmpty() ? codes.get(0) : !topics.isEmpty() ? topics.get(0) : "line-" + i;
            if (!seen.add(key + ":" + i)) {
                continue;
            }
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("eventCodes", codes);
            metadata.put("topics", topics);
            metadata.put("payloadFields", payloadFields(context(lines, i)));
            metadata.put("line", i);
            metadata.put("signals", signals(line));
            result.add(slice(page, "event:" + index, "EVENT", key, sourcePath(page, nearestTitle(lines, i, "Events")),
                    context(lines, i), line.trim(), 0.86d, index, metadata));
            index++;
        }
        return result;
    }

    private List<SourceSlice> apiSlices(KnowledgePage page, String[] lines) {
        List<SourceSlice> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int index = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            Matcher methodPath = API_METHOD_PATH.matcher(line);
            boolean matched = false;
            while (methodPath.find()) {
                String method = methodPath.group(1).toUpperCase(Locale.ROOT);
                String path = methodPath.group(2);
                String key = method + " " + path;
                if (seen.add(key)) {
                    result.add(apiSlice(page, lines, i, index++, key, method, path));
                }
                matched = true;
            }
            if (matched) {
                continue;
            }
            Matcher pathMatcher = API_PATH.matcher(line);
            while (pathMatcher.find()) {
                String path = pathMatcher.group(1);
                if (seen.add(path)) {
                    result.add(apiSlice(page, lines, i, index++, path, "", path));
                }
            }
        }
        return result;
    }

    private SourceSlice apiSlice(KnowledgePage page, String[] lines, int lineIndex, int index, String key, String method, String path) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("method", method);
        metadata.put("path", path);
        metadata.put("line", lineIndex);
        metadata.put("payloadFields", payloadFields(context(lines, lineIndex)));
        metadata.put("signals", signals(context(lines, lineIndex)));
        return slice(page, "api:" + index, "API", key, sourcePath(page, nearestTitle(lines, lineIndex, "API")),
                context(lines, lineIndex), lines[lineIndex].trim(), 0.88d, index, metadata);
    }

    private List<SourceSlice> configurationSlices(KnowledgePage page, String[] lines) {
        List<SourceSlice> result = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            Matcher kv = CONFIG_KEY_VALUE.matcher(line);
            boolean marker = containsAny(line, "config", "configuration", "setting", "parameter", "topic-config",
                    "application.", "service.", "yaml", "properties", "конфиг", "параметр");
            if (!kv.matches() && !marker) {
                continue;
            }
            String key = kv.matches() ? clean(kv.group(1)) : shortTitle(line);
            String value = kv.matches() ? clean(kv.group(2)) : "";
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("key", key);
            metadata.put("value", value);
            metadata.put("line", i);
            metadata.put("signals", signals(line));
            result.add(slice(page, "config:" + index, "CONFIGURATION", key, sourcePath(page, nearestTitle(lines, i, "Configuration")),
                    context(lines, i), line.trim(), 0.84d, index, metadata));
            index++;
        }
        return result;
    }

    private List<SourceSlice> citationSnippets(KnowledgePage page, String[] lines) {
        List<SourceSlice> result = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < lines.length && result.size() < 48; i++) {
            String line = clean(lines[i]);
            if (line.length() < 24) {
                continue;
            }
            if (MARKDOWN_TABLE_SEPARATOR.matcher(line).matches()) {
                continue;
            }
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("line", i);
            metadata.put("signals", signals(line));
            result.add(slice(page, "citation:" + index, "CITATION_SNIPPET", shortTitle(line),
                    sourcePath(page, nearestTitle(lines, i, "Evidence")), context(lines, i), line, 0.72d, index, metadata));
            index++;
        }
        return result;
    }

    private SourceSlice slice(
            KnowledgePage page,
            String localId,
            String kind,
            String title,
            String sourcePath,
            String content,
            String sourceSnippet,
            double confidence,
            int order,
            Map<String, Object> metadata) {

        UUID pageId = page == null ? null : page.getId();
        String prefix = pageId == null ? "unknown" : pageId.toString();
        Map<String, Object> enriched = new LinkedHashMap<>(metadata == null ? Map.of() : metadata);
        enriched.put("sourceInventory", true);
        enriched.put("kind", kind);
        return new SourceSlice(
                "source-inventory:" + prefix + ":" + localId,
                kind,
                text(title, kind),
                text(sourcePath, safeTitle(page)),
                content == null ? "" : content,
                snippet(sourceSnippet),
                confidence,
                order,
                enriched);
    }

    private List<String> splitMarkdownRow(String row) {
        String trimmed = text(row, "");
        if (trimmed.startsWith("|")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.endsWith("|")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        List<String> result = new ArrayList<>();
        for (String cell : trimmed.split("\\|")) {
            String text = clean(cell);
            if (hasText(text)) {
                result.add(text);
            }
        }
        return result;
    }

    private List<String> payloadFields(String text) {
        List<String> result = new ArrayList<>();
        Matcher matcher = PAYLOAD_FIELD.matcher(text == null ? "" : text);
        while (matcher.find() && result.size() < 24) {
            result.add(matcher.group(1));
        }
        return result.stream().distinct().toList();
    }

    private List<String> matches(Pattern pattern, String line) {
        List<String> result = new ArrayList<>();
        Matcher matcher = pattern.matcher(line == null ? "" : line);
        while (matcher.find() && result.size() < 24) {
            result.add(matcher.group());
        }
        return result.stream().distinct().toList();
    }

    private List<String> signals(String text) {
        List<String> signals = new ArrayList<>();
        if (containsAny(text, "required", "must", "shall", "долж", "обяз")) {
            signals.add("REQUIREMENT");
        }
        if (containsAny(text, "event", "topic", "payload", "событ", "топик", "kafka")) {
            signals.add("EVENT");
        }
        if (containsAny(text, "api", "endpoint", "request", "response", "запрос", "ответ")) {
            signals.add("API");
        }
        if (containsAny(text, "config", "setting", "parameter", "конфиг", "параметр")) {
            signals.add("CONFIGURATION");
        }
        if (containsAny(text, "risk", "priority", "риск", "приоритет")) {
            signals.add("RISK");
        }
        return signals.stream().distinct().toList();
    }

    private boolean containsAny(String text, String... needles) {
        String value = text(text, "").toLowerCase(Locale.ROOT);
        for (String needle : needles) {
            if (hasText(needle) && value.contains(needle.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String context(String[] lines, int center) {
        return joinLines(lines, Math.max(0, center - CONTEXT_RADIUS), Math.min(lines.length, center + CONTEXT_RADIUS + 1));
    }

    private String joinLines(String[] lines, int startInclusive, int endExclusive) {
        StringBuilder builder = new StringBuilder();
        for (int i = Math.max(0, startInclusive); i < Math.min(lines.length, endExclusive); i++) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(lines[i]);
        }
        return builder.toString();
    }

    private String nearestTitle(String[] lines, int fromLine, String fallback) {
        for (int i = Math.max(0, fromLine); i >= 0; i--) {
            Matcher matcher = MARKDOWN_HEADING.matcher(lines[i]);
            if (matcher.matches()) {
                return clean(matcher.group(2));
            }
        }
        return fallback;
    }

    private String sourcePath(KnowledgePage page, String title) {
        String pageTitle = safeTitle(page);
        String sectionTitle = text(title, "");
        if (!hasText(pageTitle)) {
            return sectionTitle;
        }
        return hasText(sectionTitle) ? pageTitle + " / " + sectionTitle : pageTitle;
    }

    private String safeTitle(KnowledgePage page) {
        return page == null ? "Source" : text(page.getTitle(), "Source");
    }

    private String shortTitle(String value) {
        String normalized = clean(value);
        if (normalized.length() <= 90) {
            return normalized;
        }
        return normalized.substring(0, 87).trim() + "...";
    }

    private String snippet(String value) {
        String normalized = clean(value);
        if (normalized.length() <= 1000) {
            return normalized;
        }
        return normalized.substring(0, 997).trim() + "...";
    }

    private String clean(String value) {
        return text(value, "").replaceAll("\\s+", " ").trim();
    }

    private String text(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record Heading(int lineIndex, int level, String title) {
    }
}
