package com.svedentsov.qa.ingestion;

import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.BodyElementType;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.tika.Tika;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.ToXMLContentHandler;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Service;
import org.xml.sax.ContentHandler;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
public class ContentExtractionService {

    private final Tika tika = new Tika();
    private final AutoDetectParser parser = new AutoDetectParser();

    public String extractContent(Path path, String mimeType) {
        log.debug("Извлечение контента из файла: {}, тип: {}", path, mimeType);

        String content;
        if (isDocx(mimeType, path)) {
            content = parseDocxAsMarkdown(path);
        } else if (isPlainText(mimeType)) {
            try {
                content = Files.readString(path, StandardCharsets.UTF_8);
            } catch (IOException e) {
                log.warn("Не удалось прочитать {} как простой текст, пробую Tika...", path);
                content = parseWithTika(path);
            }
        } else {
            content = parseWithTikaAsMarkdown(path, mimeType);
        }

        return normalizeText(content);
    }

    private String parseWithTikaAsMarkdown(Path path, String mimeType) {
        try (InputStream stream = Files.newInputStream(path)) {
            ContentHandler handler = new ToXMLContentHandler();
            Metadata metadata = new Metadata();
            if (mimeType != null && !mimeType.isBlank()) {
                metadata.set(Metadata.CONTENT_TYPE, mimeType);
            }
            parser.parse(stream, handler, metadata, new ParseContext());
            String markdown = htmlToMarkdown(handler.toString());
            if (!markdown.isBlank()) {
                return markdown;
            }
            return parseWithTika(path);
        } catch (Exception e) {
            log.warn("Не удалось сохранить структуру документа {}, пробую обычное извлечение текста: {}", path, e.getMessage());
            return parseWithTika(path);
        }
    }

    private String parseDocxAsMarkdown(Path path) {
        try (InputStream stream = Files.newInputStream(path);
             XWPFDocument document = new XWPFDocument(stream)) {
            StringBuilder markdown = new StringBuilder();
            for (IBodyElement element : document.getBodyElements()) {
                if (element.getElementType() == BodyElementType.PARAGRAPH) {
                    appendParagraph(markdown, (XWPFParagraph) element);
                } else if (element.getElementType() == BodyElementType.TABLE) {
                    markdown.append(renderDocxTable((XWPFTable) element)).append("\n");
                }
            }
            return markdown.toString();
        } catch (Exception e) {
            log.warn("Не удалось извлечь DOCX {} с сохранением структуры, пробую Tika: {}", path, e.getMessage());
            return parseWithTikaAsMarkdown(path, "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        }
    }

    private void appendParagraph(StringBuilder markdown, XWPFParagraph paragraph) {
        String text = renderParagraphRuns(paragraph);
        if (text.isBlank()) {
            markdown.append("\n");
            return;
        }

        String style = paragraph.getStyle();
        if (style != null && style.toLowerCase(Locale.ROOT).startsWith("heading")) {
            int level = Math.min(6, Math.max(1, Character.getNumericValue(style.charAt(style.length() - 1))));
            markdown.append("\n").append("#".repeat(level)).append(" ").append(text).append("\n\n");
            return;
        }

        if (paragraph.getNumID() != null) {
            markdown.append("- ").append(text).append("\n");
            return;
        }

        markdown.append(text).append("\n\n");
    }

    private String renderParagraphRuns(XWPFParagraph paragraph) {
        StringBuilder text = new StringBuilder();
        for (XWPFRun run : paragraph.getRuns()) {
            String value = run.text();
            if (value == null || value.isEmpty()) {
                continue;
            }
            value = escapeMarkdown(value);
            if (run.isBold()) {
                value = "**" + value + "**";
            }
            if (run.isItalic()) {
                value = "*" + value + "*";
            }
            text.append(value);
        }
        String rendered = text.toString();
        return rendered.isBlank() ? paragraph.getText() : rendered;
    }

    private String renderDocxTable(XWPFTable table) {
        List<List<String>> rows = new ArrayList<>();
        for (XWPFTableRow row : table.getRows()) {
            rows.add(row.getTableCells().stream()
                    .map(this::renderDocxTableCell)
                    .toList());
        }
        if (rows.isEmpty()) {
            return "";
        }

        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        StringBuilder markdown = new StringBuilder("\n");
        appendTableRow(markdown, rows.getFirst(), columns);
        markdown.append("|");
        for (int i = 0; i < columns; i++) {
            markdown.append(" --- |");
        }
        markdown.append("\n");
        for (int i = 1; i < rows.size(); i++) {
            appendTableRow(markdown, rows.get(i), columns);
        }
        return markdown.toString();
    }

    private String renderDocxTableCell(XWPFTableCell cell) {
        String value = cell.getParagraphs().stream()
                .map(this::renderParagraphRuns)
                .filter(text -> !text.isBlank())
                .map(this::cleanInline)
                .toList()
                .stream()
                .reduce((left, right) -> left + "\\n" + right)
                .orElse("");
        return escapeTableCell(value);
    }

    private String parseWithTika(Path path) {
        try (InputStream stream = Files.newInputStream(path)) {
            tika.setMaxStringLength(10 * 1024 * 1024);
            return tika.parseToString(stream);
        } catch (Exception e) {
            log.error("Ошибка при извлечении текста из файла: {}", path, e);
            throw new ProcessingException("Не удалось извлечь текст из файла " + path.getFileName(), e);
        }
    }

    private boolean isPlainText(String mimeType) {
        if (mimeType == null) return false;
        return mimeType.startsWith("text/") ||
                mimeType.contains("json") ||
                mimeType.contains("xml") ||
                mimeType.contains("javascript") ||
                mimeType.contains("x-java-source") ||
                mimeType.contains("yaml");
    }

    private boolean isDocx(String mimeType, Path path) {
        String fileName = path.getFileName() != null ? path.getFileName().toString().toLowerCase(Locale.ROOT) : "";
        return fileName.endsWith(".docx") ||
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equalsIgnoreCase(mimeType);
    }

    private String htmlToMarkdown(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        Document document = Jsoup.parse(html);
        String markdown = renderChildren(document.body());
        return markdown.replaceAll("[ \\t\\u00A0]+", " ")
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
                    .map(cell -> escapeTableCell(cleanInline(renderChildren(cell))))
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
                        .replaceAll("[ \\t\\u00A0]+", " ")
                        .replaceAll("(\\r?\\n){3,}", "\n\n"));
            }
        }
        return normalized.toString();
    }
}
