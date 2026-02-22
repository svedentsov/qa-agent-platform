package com.example.ragollama.crawler.web;

import com.example.ragollama.agent.*;
import com.example.ragollama.crawler.web.model.CrawlResult;
import com.example.ragollama.crawler.web.model.FetchOptions;
import com.example.ragollama.crawler.web.tool.WebPageFetcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для извлечения текстового содержимого веб-страниц.
 * Поддерживает различные форматы контента и очистку от шума.
 */
@Slf4j
@Component
@Toolbox(name = "WebCrawlingTools", description = "Инструменты для crawling веб-страниц и извлечения контента.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"web-crawler", "scraping", "content-extraction"})
@RequiredArgsConstructor
public class WebCrawlerAgent implements ToolAgent {

    public static final String URL_KEY = "url";
    public static final String DEPTH_KEY = "depth";
    public static final String EXTRACT_LINKS_KEY = "extractLinks";
    public static final String TIMEOUT_KEY = "timeoutMs";
    public static final String USER_AGENT_KEY = "userAgent";
    public static final String SELECTOR_KEY = "selector";

    private final WebPageFetcher webPageFetcher;

    @Override
    public String getName() {
        return "web-crawler";
    }

    @Override
    public String getDescription() {
        return "Извлекает текстовое содержимое веб-страницы по её URL.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = context.payload();
        return payload.containsKey(URL_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String url = (String) payload.get(URL_KEY);
        Integer depth = (Integer) payload.getOrDefault(DEPTH_KEY, 0);
        Boolean extractLinks = (Boolean) payload.getOrDefault(EXTRACT_LINKS_KEY, false);
        Integer timeoutMs = (Integer) payload.getOrDefault(TIMEOUT_KEY, 30000);
        String userAgent = (String) payload.get(USER_AGENT_KEY);
        String selector = (String) payload.get(SELECTOR_KEY);

        log.info("WebCrawlerAgent: извлечение содержимого с {}", url);

        return webPageFetcher.fetch(url, FetchOptions.builder()
                        .timeoutMs(timeoutMs)
                        .userAgent(userAgent)
                        .selector(selector)
                        .extractLinks(extractLinks)
                        .build())
                .map(result -> {
                    String summary = String.format("Успешно извлечено содержимое с %s. Длина текста: %d символов",
                            url, result.getText().length());
                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "url", url,
                                    "title", result.getTitle() != null ? result.getTitle() : "",
                                    "text", result.getText(),
                                    "links", result.getLinks() != null ? result.getLinks() : java.util.Collections.emptyList(),
                                    "metadata", result.getMetadata() != null ? result.getMetadata() : Map.of()
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при извлечении содержимого с {}: {}", url, error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при извлечении содержимого: " + error.getMessage(),
                            Map.of("url", url, "error", error.getMessage())
                    ));
                });
    }
}