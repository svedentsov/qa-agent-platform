package com.example.ragollama.ingestion.splitter;

import com.example.ragollama.shared.tokenization.TokenizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Реализация {@link DocumentSplitterStrategy}, использующая рекурсивный подход
 * к разделению текста.
 * <p>
 * Стратегия последовательно применяет разделители из {@link SplitterConfig}
 * (от крупных к мелким), пытаясь создать чанки, которые максимально близки
 * к целевому размеру, не разрывая при этом семантически связанные части текста.
 * <p>
 * Эта стратегия имеет самый низкий приоритет и выступает в роли
 * **fallback-механизма** для всех типов документов, для которых не нашлось
 * более специфичной стратегии (например, для простого текста).
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@RequiredArgsConstructor
public class RecursiveTextSplitterStrategy implements DocumentSplitterStrategy {

    private final TokenizationService tokenizationService;

    // Коэффициент безопасности. JTokkit (cl100k_base) часто насчитывает меньше токенов,
    // чем BERT-токенизаторы локальных моделей. Умножаем целевой размер на 0.85,
    // чтобы создать буфер.
    private static final double SAFETY_MARGIN = 0.85;

    @Override
    public boolean supports(Document document) {
        return true;
    }

    @Override
    public List<Document> split(Document document, SplitterConfig config) {
        if (document.getText() == null || document.getText().isBlank()) {
            return Collections.emptyList();
        }

        // Применяем маржу безопасности к целевому размеру
        int safeChunkSize = (int) (config.chunkSize() * SAFETY_MARGIN);

        // Создаем "безопасный" конфиг для внутреннего использования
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
                    List<String> subTexts = Arrays.asList(text.split(nextDelimiter));
                    List<String> remainingDelimiters = delimiters.subList(1, delimiters.size());
                    finalChunks.addAll(splitRecursively(subTexts, remainingDelimiters, config));
                }
            }
        }
        return mergeChunks(finalChunks, config);
    }

    private List<String> mergeChunks(List<String> fragments, SplitterConfig config) {
        List<String> merged = new ArrayList<>();
        StringBuilder currentChunk = new StringBuilder();

        // Буфер не используется в простой реализации, для простоты удалим сложную логику overlap,
        // так как главная цель - не превысить лимит.

        for (String fragment : fragments) {
            if (fragment.isBlank()) continue;

            // Добавляем пробел, если это не начало чанка
            String fragmentToAdd = (currentChunk.length() > 0 ? " " : "") + fragment;

            int fragmentTokens = tokenizationService.countTokens(fragmentToAdd);
            int currentTokens = tokenizationService.countTokens(currentChunk.toString());

            if (currentTokens + fragmentTokens > config.chunkSize()) {
                if (currentChunk.length() > 0) {
                    merged.add(currentChunk.toString().trim());
                    currentChunk.setLength(0); // Очищаем билдер

                    // Здесь можно было бы реализовать overlap, взяв последние N слов из предыдущего чанка
                }
                // Если сам фрагмент больше чанка (должен был быть разбит forceSplit), кладем как есть
                currentChunk.append(fragment);
            } else {
                currentChunk.append(fragmentToAdd);
            }
        }

        if (currentChunk.length() > 0) {
            merged.add(currentChunk.toString().trim());
        }
        return merged;
    }

    private List<String> forceSplit(String text, int chunkSize) {
        List<String> chunks = new ArrayList<>();
        String remainingText = text;

        // Защита от бесконечного цикла: если truncate возвращает пустую строку или не уменьшает текст
        while (tokenizationService.countTokens(remainingText) > chunkSize) {
            String chunk = tokenizationService.truncate(remainingText, chunkSize);

            // Если truncate не смог отрезать (например, один очень длинный токен/слово),
            // принудительно режем по символам
            if (chunk.length() == 0 || chunk.length() >= remainingText.length()) {
                // Грубая нарезка: 1 токен ~= 4 символа. Берем chunkSize * 3 для гарантии
                int charLimit = Math.min(chunkSize * 3, remainingText.length());
                chunk = remainingText.substring(0, charLimit);
            }

            chunks.add(chunk);
            remainingText = remainingText.substring(chunk.length());
        }
        if (!remainingText.isBlank()) {
            chunks.add(remainingText);
        }
        return chunks;
    }
}
