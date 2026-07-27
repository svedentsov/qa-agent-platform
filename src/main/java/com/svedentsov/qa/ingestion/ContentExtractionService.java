package com.svedentsov.qa.ingestion;

import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
public class ContentExtractionService {

    private final DocumentParserClient documentParserClient;
    private final long maxPlainTextBytes;

    @Autowired
    public ContentExtractionService(
            DocumentParserClient documentParserClient,
            @Value("${app.file-storage.max-file-size-mb:25}") long maxFileSizeMb
    ) {
        if (maxFileSizeMb < 1 || maxFileSizeMb > 128) {
            throw new IllegalArgumentException("File extraction limit must be between 1 MiB and 128 MiB");
        }
        this.documentParserClient = documentParserClient;
        this.maxPlainTextBytes = Math.multiplyExact(maxFileSizeMb, 1024L * 1024L);
    }

    public ContentExtractionService(DocumentParserClient documentParserClient) {
        this(documentParserClient, 25);
    }

    public String extractContent(Path path, String mimeType) {
        String fileName = path != null && path.getFileName() != null
                ? path.getFileName().toString()
                : "unknown";
        log.debug("Извлечение контента из файла: {}, тип: {}", fileName, mimeType);

        String content;
        if (isPlainText(mimeType)) {
            try {
                if (Files.size(path) > maxPlainTextBytes) {
                    throw new ProcessingException("Text document exceeds the configured extraction limit");
                }
                content = Files.readString(path, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new ProcessingException("Text document cannot be read", e);
            }
        } else {
            content = parseWithIsolatedParser(path, mimeType);
        }

        return normalizeText(content);
    }

    private String parseWithIsolatedParser(Path path, String mimeType) {
        String extracted = documentParserClient.parse(path, mimeType);
        String markdown = htmlToMarkdown(extracted);
        return markdown.isBlank() ? extracted : markdown;
    }

    private boolean isPlainText(String mimeType) {
        if (mimeType == null) return false;
        String normalized = mimeType.toLowerCase(Locale.ROOT).split(";", 2)[0].strip();
        return normalized.startsWith("text/")
                || normalized.equals("application/json")
                || normalized.endsWith("+json")
                || normalized.equals("application/xml")
                || normalized.endsWith("+xml")
                || normalized.equals("application/javascript")
                || normalized.equals("application/x-javascript")
                || normalized.equals("application/yaml")
                || normalized.equals("application/x-yaml");
    }

    private String htmlToMarkdown(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        Document document = Jsoup.parse(html);
        String markdown = renderChildren(document.body());
        return markdown.replaceAll("[ \\t\u00A0]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("(\\r?\\n){3,}", "\n\n")
                .trim();
    }

    private String renderChildren(Element element) {
        StringBuilder result = new StringBuilder();
        for (Node child : element.childNodes()) {
            result.append(renderNode(child));
        }
        return result.toString();
    }

    private String renderNode(Node node) {
        if (node instanceof TextNode textNode) {
            return textNode.text();
        }
        if (!(node instanceof Element element)) {
            return "";
        }

        String tag = element.tagName().toLowerCase(Locale.ROOT);
        return switch (tag) {
            case "h1", "h2", "h3", "h4", "h5", "h6" -> "\n\n" + "#".repeat(Integer.parseInt(tag.substring(1))) + " "
                    + cleanInline(renderChildren(element)) + "\n\n";
            case "p" -> renderChildren(element) + "\n\n";
            case "br" -> "\n";
            case "strong", "b" -> "**" + cleanInline(renderChildren(element)) + "**";
            case "em", "i" -> "*" + cleanInline(renderChildren(element)) + "*";
            case "code" -> "`" + cleanInline(renderChildren(element)) + "`";
            case "pre" -> "\n\n```\n" + element.text().strip() + "\n```\n\n";
            case "ul" -> renderList(element, false);
            case "ol" -> renderList(element, true);
            case "table" -> renderTable(element);
            case "thead", "tbody", "tfoot", "tr", "th", "td" -> renderChildren(element);
            case "div", "section", "article", "main", "body" -> renderChildren(element);
            default -> renderChildren(element);
        };
    }

    private String renderList(Element list, boolean ordered) {
        StringBuilder result = new StringBuilder("\n");
        Elements items = list.children().select("> li");
        int index = 1;
        for (Element item : items) {
            String marker = ordered ? index++ + ". " : "- ";
            result.append(marker).append(cleanBlock(renderChildren(item))).append("\n");
        }
        return result.append("\n").toString();
    }

    private String renderTable(Element table) {
        Elements rows = table.select("tr");
        if (rows.isEmpty()) {
            return "";
        }

        List<List<String>> tableRows = new ArrayList<>();
        for (Element row : rows) {
            Elements cells = row.select("th, td");
            if (cells.isEmpty()) {
                continue;
            }
            tableRows.add(cells.stream()
                    .map(cell -> escapeTableCell(cleanTableCell(renderChildren(cell))))
                    .toList());
        }
        if (tableRows.isEmpty()) {
            return "";
        }

        int columns = tableRows.stream().mapToInt(List::size).max().orElse(0);
        StringBuilder markdown = new StringBuilder("\n\n");
        appendTableRow(markdown, tableRows.getFirst(), columns);
        markdown.append("|");
        for (int i = 0; i < columns; i++) {
            markdown.append(" --- |");
        }
        markdown.append("\n");
        for (int i = 1; i < tableRows.size(); i++) {
            appendTableRow(markdown, tableRows.get(i), columns);
        }
        return markdown.append("\n").toString();
    }

    private void appendTableRow(StringBuilder markdown, List<String> row, int columns) {
        markdown.append("|");
        for (int i = 0; i < columns; i++) {
            markdown.append(" ")
                    .append(i < row.size() ? row.get(i) : "")
                    .append(" |");
        }
        markdown.append("\n");
    }

    private String escapeTableCell(String value) {
        return value.replace("|", "\\|")
                .replace("\r", " ")
                .replace("\n", "\\n");
    }

    private String cleanInline(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }

    private String cleanTableCell(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("[ \\t]*\\r?\\n[ \\t]*", "\n")
                .replaceAll("\\n{2,}", "\n")
                .strip();
    }

    private String cleanBlock(String value) {
        return value == null ? "" : value.strip();
    }

    private String escapeMarkdown(String value) {
        return value.replace("\\", "\\\\")
                .replace("`", "\\`");
    }

    private String normalizeText(String text) {
        if (text == null) return "";
        return normalizeOutsideCodeFences(normalizeJsonBreakBlocks(text))
                .trim();
    }

    private String normalizeJsonBreakBlocks(String text) {
        String[] blocks = text.split("(?m)(\\r?\\n){2,}", -1);
        if (blocks.length == 1) {
            return normalizeJsonBreakBlock(text);
        }

        StringBuilder normalized = new StringBuilder();
        for (String block : blocks) {
            if (!normalized.isEmpty()) {
                normalized.append("\n\n");
            }
            normalized.append(normalizeJsonBreakBlock(block));
        }
        return normalized.toString();
    }

    private String normalizeJsonBreakBlock(String block) {
        if (!containsHtmlBreak(block)) {
            return block;
        }

        String decoded = replaceHtmlBreaks(block).trim();
        if (!looksLikeJsonBlock(decoded)) {
            return block;
        }

        return "```json\n" + decoded + "\n```";
    }

    private boolean containsHtmlBreak(String value) {
        return value != null && value.matches("(?is).*(&lt;\\s*br\\s*/?\\s*&gt;|<\\s*br\\s*/?\\s*>).*");
    }

    private String replaceHtmlBreaks(String value) {
        return value
                .replaceAll("(?i)&lt;\\s*br\\s*/?\\s*&gt;", "\n")
                .replaceAll("(?i)<\\s*br\\s*/?\\s*>", "\n");
    }

    private boolean looksLikeJsonBlock(String value) {
        String trimmed = value.strip();
        boolean object = trimmed.startsWith("{") && trimmed.endsWith("}");
        boolean array = trimmed.startsWith("[") && trimmed.endsWith("]");
        return (object || array) && trimmed.contains("\"") && trimmed.lines().count() > 1;
    }

    private String normalizeOutsideCodeFences(String text) {
        String[] segments = text.split("```", -1);
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                normalized.append("```");
            }

            if (i % 2 == 1) {
                normalized.append(segments[i]);
            } else {
                normalized.append(segments[i]
                        .replaceAll("[ \\t\u00A0]+", " ")
                        .replaceAll("(\\r?\\n){3,}", "\n\n"));
            }
        }
        return normalized.toString();
    }
}
