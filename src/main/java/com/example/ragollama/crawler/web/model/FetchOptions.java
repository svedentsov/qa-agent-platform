package com.example.ragollama.crawler.web.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Опции для извлечения веб-страницы.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FetchOptions {
    
    /**
     * Таймаут в миллисекундах.
     */
    @Builder.Default
    private Integer timeoutMs = 30000;
    
    /**
     * User-Agent для запроса.
     */
    private String userAgent;
    
    /**
     * CSS селектор для извлечения конкретного контента.
     */
    private String selector;
    
    /**
     * Извлекать ли ссылки.
     */
    @Builder.Default
    private Boolean extractLinks = false;
    
    /**
     * Включать ли HTML.
     */
    @Builder.Default
    private Boolean includeHtml = false;
    
    /**
     * Глубина crawling для относительных ссылок.
     */
    @Builder.Default
    private Integer maxDepth = 0;
    
    /**
     * Максимальное количество страниц для crawling.
     */
    @Builder.Default
    private Integer maxPages = 1;
    
    /**
     * Игнорировать robots.txt.
     */
    @Builder.Default
    private Boolean ignoreRobotsTxt = false;
    
    /**
     * Следовать редиректам.
     */
    @Builder.Default
    private Boolean followRedirects = true;
    
    /**
     * Дополнительные заголовки.
     */
    private java.util.Map<String, String> headers;
}