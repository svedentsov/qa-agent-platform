package com.example.ragollama.ingestion.splitter;

import com.example.ragollama.shared.tokenization.TokenizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@Order(20)
@RequiredArgsConstructor
public class HierarchicalMarkdownSplitterStrategy implements DocumentSplitterStrategy {

    private final TokenizationService tokenizationService;
    
    private static final Pattern HEADER_PATTERN = Pattern.compile("(?m)^(#{1,3}\\s.*)$");
    private static final Pattern SENTENCE_PATTERN = Pattern.compile("(?<=[.!?])\\s+");
    private static final double SAFETY_MARGIN = 0.75;

    @Override
    public boolean supports(Document document) {
        Object source = document.getMetadata().get("source");
        return source instanceof String && ((String) source).toLowerCase().contains("confluence");
    }

    @Override
    public List<Document> split(Document document, SplitterConfig config) {
        log.debug("Применение HierarchicalMarkdownSplitterStrategy для документа: {}", document.getMetadata().get("source"));
        
        final String text = document.getText();
        if (text == null || text.isBlank()) {
            return List.of();
        }
        
        // Применяем safety margin для модели эмбеддинга
        int safeChunkSize = (int) (config.chunkSize() * SAFETY_MARGIN);
        
        List<Document> chunks = new ArrayList<>();
        List<Section> sections = extractSections(text);
        
        if (sections.isEmpty()) {
            // Если секций нет, разбиваем весь документ
            addChunkWithSizeLimit(chunks, text, document.getMetadata(), safeChunkSize);
        } else {
            // Объединяем секции в чанки с учётом размера
            StringBuilder currentChunk = new StringBuilder();
            String currentHeader = null;
            
            for (Section section : sections) {
                String sectionText = section.header() != null 
                        ? section.header() + "\n" + section.content()
                        : section.content();
                
                // Если добавление секции превысит лимит
                if (currentChunk.length() > 0 && 
                    tokenizationService.countTokens(currentChunk.toString() + "\n\n" + sectionText) > safeChunkSize) {
                    
                    // Сохраняем текущий чанк
                    addChunkWithSizeLimit(chunks, currentChunk.toString(), document.getMetadata(), safeChunkSize);
                    currentChunk = new StringBuilder();
                }
                
                // Если секция сама по себе больше лимита
                if (tokenizationService.countTokens(sectionText) > safeChunkSize) {
                    // Сначала сохраняем накопленный чанк
                    if (currentChunk.length() > 0) {
                        addChunkWithSizeLimit(chunks, currentChunk.toString(), document.getMetadata(), safeChunkSize);
                        currentChunk = new StringBuilder();
                    }
                    // Разбиваем большую секцию
                    addChunkWithSizeLimit(chunks, sectionText, document.getMetadata(), safeChunkSize);
                } else {
                    if (currentChunk.length() > 0) {
                        currentChunk.append("\n\n");
                    }
                    currentChunk.append(sectionText);
                }
            }
            
            // Добавляем последний чанк
            if (currentChunk.length() > 0) {
                addChunkWithSizeLimit(chunks, currentChunk.toString(), document.getMetadata(), safeChunkSize);
            }
        }
        
        log.debug("Markdown-документ разделен на {} чанков.", chunks.size());
        return chunks;
    }
    
    private List<Section> extractSections(String text) {
        List<Section> sections = new ArrayList<>();
        Matcher matcher = HEADER_PATTERN.matcher(text);
        
        List<Integer> headerPositions = new ArrayList<>();
        List<String> headers = new ArrayList<>();
        
        while (matcher.find()) {
            headerPositions.add(matcher.start());
            headers.add(matcher.group(1));
        }
        
        if (headerPositions.isEmpty()) {
            return sections;
        }
        
        // Если текст до первого заголовка не пустой, добавляем как секцию без заголовка
        if (headerPositions.get(0) > 0) {
            String beforeFirst = text.substring(0, headerPositions.get(0)).trim();
            if (!beforeFirst.isEmpty()) {
                sections.add(new Section(null, beforeFirst));
            }
        }
        
        // Обрабатываем секции
        for (int i = 0; i < headerPositions.size(); i++) {
            int start = headerPositions.get(i);
            int end = (i + 1 < headerPositions.size()) ? headerPositions.get(i + 1) : text.length();
            
            String header = headers.get(i);
            String content = text.substring(start + header.length(), end).trim();
            
            sections.add(new Section(header, content));
        }
        
        return sections;
    }
    
    private void addChunkWithSizeLimit(List<Document> chunks, String text, Map<String, Object> metadata, int maxTokens) {
        if (text == null || text.isBlank()) {
            return;
        }
        
        int tokenCount = tokenizationService.countTokens(text);
        
        if (tokenCount <= maxTokens) {
            chunks.add(new Document(text.trim(), metadata));
            return;
        }
        
        // Разбиваем по параграфам
        String[] paragraphs = text.split("\\n\\n");
        List<String> paragraphChunks = splitByDelimiter(paragraphs, maxTokens, "\n\n");
        
        for (String chunk : paragraphChunks) {
            if (tokenizationService.countTokens(chunk) <= maxTokens) {
                chunks.add(new Document(chunk.trim(), metadata));
            } else {
                // Разбиваем по предложениям
                List<String> sentenceChunks = splitBySentences(chunk, maxTokens);
                for (String sentenceChunk : sentenceChunks) {
                    if (tokenizationService.countTokens(sentenceChunk) <= maxTokens) {
                        chunks.add(new Document(sentenceChunk.trim(), metadata));
                    } else {
                        // Принудительное разбиение по токенам
                        forceSplit(chunk, maxTokens, metadata, chunks);
                    }
                }
            }
        }
    }
    
    private List<String> splitByDelimiter(String[] parts, int maxTokens, String delimiter) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        
        for (String part : parts) {
            if (part.isBlank()) continue;
            
            String candidate = current.length() > 0 
                    ? current + delimiter + part 
                    : part;
            
            if (tokenizationService.countTokens(candidate) <= maxTokens) {
                if (current.length() > 0) {
                    current.append(delimiter);
                }
                current.append(part);
            } else {
                if (current.length() > 0) {
                    result.add(current.toString());
                    current = new StringBuilder();
                }
                
                if (tokenizationService.countTokens(part) <= maxTokens) {
                    current.append(part);
                } else {
                    // Часть слишком большая, добавим как есть для дальнейшего разбиения
                    result.add(part);
                }
            }
        }
        
        if (current.length() > 0) {
            result.add(current.toString());
        }
        
        return result;
    }
    
    private List<String> splitBySentences(String text, int maxTokens) {
        List<String> result = new ArrayList<>();
        String[] sentences = SENTENCE_PATTERN.split(text);
        
        StringBuilder current = new StringBuilder();
        
        for (String sentence : sentences) {
            if (sentence.isBlank()) continue;
            
            String candidate = current.length() > 0 
                    ? current + " " + sentence 
                    : sentence;
            
            if (tokenizationService.countTokens(candidate) <= maxTokens) {
                if (current.length() > 0) {
                    current.append(" ");
                }
                current.append(sentence);
            } else {
                if (current.length() > 0) {
                    result.add(current.toString());
                    current = new StringBuilder();
                }
                current.append(sentence);
            }
        }
        
        if (current.length() > 0) {
            result.add(current.toString());
        }
        
        return result;
    }
    
    private void forceSplit(String text, int maxTokens, Map<String, Object> metadata, List<Document> chunks) {
        String remaining = text;
        
        while (!remaining.isBlank()) {
            if (tokenizationService.countTokens(remaining) <= maxTokens) {
                chunks.add(new Document(remaining.trim(), metadata));
                break;
            }
            
            String truncated = tokenizationService.truncate(remaining, maxTokens);
            if (truncated.isBlank()) {
                // Fallback: разбиваем по символам
                int charLimit = (int) (maxTokens * 4.0); // Примерно 4 символа на токен
                charLimit = Math.min(charLimit, remaining.length());
                truncated = remaining.substring(0, charLimit);
            }
            
            chunks.add(new Document(truncated.trim(), metadata));
            remaining = remaining.substring(truncated.length()).trim();
        }
    }
    
    private record Section(String header, String content) {}
}