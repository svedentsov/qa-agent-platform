package com.example.ragollama.ingestion.splitter;

import com.example.ragollama.shared.tokenization.TokenizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@RequiredArgsConstructor
public class RecursiveTextSplitterStrategy implements DocumentSplitterStrategy {

    private final TokenizationService tokenizationService;
    private static final double SAFETY_MARGIN = 0.75;

    @Override
    public boolean supports(Document document) {
        return true;
    }

    @Override
    public List<Document> split(Document document, SplitterConfig config) {
        if (document.getText() == null || document.getText().isBlank()) {
            return Collections.emptyList();
        }
        int safeChunkSize = (int) (config.chunkSize() * SAFETY_MARGIN);
        SplitterConfig safeConfig = new SplitterConfig(safeChunkSize, config.chunkOverlap(), config.delimiters());
        List<String> textChunks = splitRecursively(List.of(document.getText()), config.delimiters(), safeConfig);
        return textChunks.stream()
                .map(chunkText -> new Document(chunkText, document.getMetadata()))
                .toList();
    }

    private List<String> splitRecursively(List<String> texts, List<String> delimiters, SplitterConfig config) {
        if (texts.isEmpty()) {
            return Collections.emptyList();
        }
        int chunkSize = config.chunkSize();
        List<String> finalChunks = new ArrayList<>();
        for (String text : texts) {
            if (tokenizationService.countTokens(text) <= chunkSize) {
                finalChunks.add(text);
            } else {
                if (delimiters.isEmpty()) {
                    finalChunks.addAll(forceSplit(text, chunkSize));
                } else {
                    String nextDelimiter = delimiters.getFirst();
                    String[] split = text.split(nextDelimiter);
                    List<String> subTexts = new ArrayList<>();
                    for (String s : split) {
                        if (!s.isBlank()) {
                            subTexts.add(s);
                        }
                    }
                    List<String> remainingDelimiters = delimiters.subList(1, delimiters.size());
                    finalChunks.addAll(splitRecursively(subTexts, remainingDelimiters, config));
                }
            }
        }
        return finalChunks;
    }

    private List<String> forceSplit(String text, int chunkSize) {
        List<String> chunks = new ArrayList<>();
        String remainingText = text;

        while (!remainingText.isEmpty()) {
            if (tokenizationService.countTokens(remainingText) <= chunkSize) {
                chunks.add(remainingText);
                break;
            }
            String chunk = tokenizationService.truncate(remainingText, chunkSize);
            if (chunk.isEmpty()) {
                // Режем жестко по символам (1 токен ~ 4 символа, берем с запасом 2 символа на токен)
                int charLimit = Math.min(remainingText.length(), chunkSize * 2);
                chunk = remainingText.substring(0, charLimit);
            }
            chunks.add(chunk);
            remainingText = remainingText.substring(chunk.length());
        }
        return chunks;
    }
}
