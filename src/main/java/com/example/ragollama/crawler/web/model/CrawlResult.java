package com.example.ragollama.crawler.web.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Результат crawling веб-страницы.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CrawlResult {
    
    /**
     * URL страницы.
     */
    private String url;
    
    /**
     * Заголовок страницы.
     */
    private String title;
    
    /**
     * Извлечённый текст.
     */
    private String text;
    
    /**
     * HTML контент (опционально).
     */
    private String html;
    
    /**
     * Извлечённые ссылки.
     */
    private List<String> links;
    
    /**
     * Метаданные страницы.
     */
    private Map<String, Object> metadata;
    
    /**
     * Время загрузки в мс.
     */
    private long loadTimeMs;
    
    /**
     * HTTP статус код.
     */
    private int statusCode;
    
    /**
     * Content-Type.
     */
    private String contentType;
    
    /**
     * Кодировка.
     */
    private String charset;
}