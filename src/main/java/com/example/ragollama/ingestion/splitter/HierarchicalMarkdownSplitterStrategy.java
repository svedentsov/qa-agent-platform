package com.example.ragollama.ingestion.splitter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@Order(20)
public class HierarchicalMarkdownSplitterStrategy implements DocumentSplitterStrategy {

    private static final Pattern H2_HEADER_PATTERN = Pattern.compile("(?m)^##\\s.*$");

    @Override
    public boolean supports(Document document) {
        Object source = document.getMetadata().get("source");
        return source instanceof String && ((String) source).toLowerCase().contains("confluence");
    }

    @Override
    public List<Document> split(Document document, SplitterConfig config) {
        log.debug("Применение HierarchicalMarkdownSplitterStrategy для документа: {}", document.getMetadata().get("source"));
        final String text = document.getText();
        List<Document> parentChunks = new ArrayList<>();
        Matcher matcher = H2_HEADER_PATTERN.matcher(text);
        int lastEnd = 0;
        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                String chunkText = text.substring(lastEnd, matcher.start()).trim();
                if (!chunkText.isEmpty()) {
                    parentChunks.add(new Document(chunkText, document.getMetadata()));
                }
            }
            lastEnd = matcher.start();
        }
        if (lastEnd < text.length()) {
            String chunkText = text.substring(lastEnd).trim();
            if (!chunkText.isEmpty()) {
                parentChunks.add(new Document(chunkText, document.getMetadata()));
            }
        }
        if (parentChunks.isEmpty() && !text.isBlank()) {
            parentChunks.add(document);
        }
        log.debug("Markdown-документ разделен на {} родительских чанков.", parentChunks.size());
        return parentChunks;
    }
}
