package com.svedentsov.qa.crawler.web.tool;

import com.svedentsov.qa.crawler.web.model.CrawlResult;
import com.svedentsov.qa.crawler.web.model.FetchOptions;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Сервис для извлечения и парсинга веб-страниц.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebPageFetcher {

    private final WebClient.Builder webClientBuilder;
    private final OutboundUriPolicy outboundUriPolicy;

    private static final String DEFAULT_USER_AGENT = "Mozilla/5.0 (compatible; RAG-Bot/1.0; +https://example.com/bot)";
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    /**
     * Извлекает содержимое веб-страницы.
     *
     * @param url     URL страницы
     * @param options опции извлечения
     * @return результат crawling
     */
    public Mono<CrawlResult> fetch(String url, FetchOptions options) {
        log.debug("Извлечение содержимого с {}", url);

        long startTime = System.currentTimeMillis();
        String userAgent = options.getUserAgent() != null ? options.getUserAgent() : DEFAULT_USER_AGENT;

        return outboundUriPolicy.requireAllowed(url, "web crawler URL")
                .flatMap(uri -> webClientBuilder.build()
                        .get()
                        .uri(uri)
                        .header("User-Agent", userAgent)
                        .accept(
                                MediaType.TEXT_HTML,
                                MediaType.APPLICATION_XHTML_XML,
                                MediaType.APPLICATION_JSON,
                                MediaType.TEXT_PLAIN
                        )
                        .headers(headers -> applySafeHeaders(headers, options))
                        .retrieve()
                        .bodyToMono(String.class))
                .defaultIfEmpty("")
                .map(html -> parseHtml(url, html, options, System.currentTimeMillis() - startTime))
                .onErrorResume(error -> {
                    log.error("Ошибка при извлечении {}: {}", url, error.getMessage());
                    return Mono.just(CrawlResult.builder()
                            .url(url)
                            .statusCode(500)
                            .loadTimeMs(System.currentTimeMillis() - startTime)
                            .metadata(Map.of("error", error.getMessage() == null ? "fetch failed" : error.getMessage()))
                            .build());
                });
    }

    private void applySafeHeaders(org.springframework.http.HttpHeaders target, FetchOptions options) {
        if (options.getHeaders() == null || options.getHeaders().isEmpty()) {
            return;
        }
        Set<String> allowed = Set.of("accept-language", "cache-control", "if-none-match", "if-modified-since");
        options.getHeaders().forEach((name, value) -> {
            if (name != null && value != null && allowed.contains(name.trim().toLowerCase())) {
                target.add(name, value);
            }
        });
    }

    /**
     * Парсит HTML и извлекает структурированный контент.
     */
    private CrawlResult parseHtml(String url, String html, FetchOptions options, long loadTimeMs) {
        Document doc = Jsoup.parse(html, url);

        // Извлечение заголовка
        String title = doc.title();

        // Извлечение основного текста
        String text;
        if (options.getSelector() != null && !options.getSelector().isEmpty()) {
            Element selectedElement = doc.selectFirst(options.getSelector());
            text = selectedElement != null ? cleanText(selectedElement.text()) : "";
        } else {
            // Удаление нежелательных элементов
            doc.select("script, style, nav, header, footer, aside, noscript").remove();
            text = cleanText(doc.body() != null ? doc.body().text() : "");
        }

        // Извлечение ссылок
        List<String> links = new ArrayList<>();
        if (Boolean.TRUE.equals(options.getExtractLinks())) {
            Elements linkElements = doc.select("a[href]");
            for (Element link : linkElements) {
                String href = link.absUrl("href");
                if (!href.isEmpty() && !links.contains(href)) {
                    links.add(href);
                }
            }
        }

        // Извлечение метаданных
        Map<String, Object> metadata = extractMetadata(doc);

        return CrawlResult.builder()
                .url(url)
                .title(title)
                .text(text)
                .html(Boolean.TRUE.equals(options.getIncludeHtml()) ? html : null)
                .links(links)
                .metadata(metadata)
                .loadTimeMs(loadTimeMs)
                .statusCode(200)
                .contentType("text/html")
                .charset(doc.outputSettings().charset().name())
                .build();
    }

    /**
     * Очищает текст от лишних пробелов и переносов строк.
     */
    private String cleanText(String text) {
        if (text == null) {
            return "";
        }
        return WHITESPACE_PATTERN.matcher(text.trim()).replaceAll(" ");
    }

    /**
     * Извлекает метаданные из HTML.
     */
    private Map<String, Object> extractMetadata(Document doc) {
        Map<String, Object> metadata = new HashMap<>();

        // Meta tags
        Elements metaTags = doc.select("meta");
        for (Element meta : metaTags) {
            String name = meta.attr("name");
            String property = meta.attr("property");
            String content = meta.attr("content");

            if (!name.isEmpty()) {
                metadata.put(name, content);
            } else if (!property.isEmpty()) {
                metadata.put(property, content);
            }
        }

        // Open Graph
        Elements ogTags = doc.select("meta[property^=og:]");
        Map<String, String> openGraph = new HashMap<>();
        for (Element og : ogTags) {
            String property = og.attr("property").substring(3); // remove "og:"
            openGraph.put(property, og.attr("content"));
        }
        if (!openGraph.isEmpty()) {
            metadata.put("openGraph", openGraph);
        }

        // Twitter Cards
        Elements twitterTags = doc.select("meta[name^=twitter:]");
        Map<String, String> twitterCards = new HashMap<>();
        for (Element twitter : twitterTags) {
            String name = twitter.attr("name").substring(8); // remove "twitter:"
            twitterCards.put(name, twitter.attr("content"));
        }
        if (!twitterCards.isEmpty()) {
            metadata.put("twitterCards", twitterCards);
        }

        // Canonical URL
        Element canonical = doc.selectFirst("link[rel=canonical]");
        if (canonical != null) {
            metadata.put("canonicalUrl", canonical.absUrl("href"));
        }

        // Language
        String lang = doc.attr("lang");
        if (!lang.isEmpty()) {
            metadata.put("language", lang);
        }

        // Description
        Element description = doc.selectFirst("meta[name=description]");
        if (description != null) {
            metadata.put("description", description.attr("content"));
        }

        // Keywords
        Element keywords = doc.selectFirst("meta[name=keywords]");
        if (keywords != null) {
            metadata.put("keywords", keywords.attr("content"));
        }

        return metadata;
    }

    /**
     * Извлекает все изображения со страницы.
     */
    public List<Map<String, String>> extractImages(Document doc, String baseUrl) {
        List<Map<String, String>> images = new ArrayList<>();
        Elements imgElements = doc.select("img[src]");

        for (Element img : imgElements) {
            Map<String, String> imageData = new HashMap<>();
            imageData.put("src", img.absUrl("src"));
            imageData.put("alt", img.attr("alt"));
            imageData.put("title", img.attr("title"));
            images.add(imageData);
        }

        return images;
    }

    /**
     * Извлекает структурированные данные (JSON-LD).
     */
    public List<Map<String, Object>> extractStructuredData(Document doc) {
        List<Map<String, Object>> structuredData = new ArrayList<>();
        Elements jsonLdScripts = doc.select("script[type=application/ld+json]");

        for (Element script : jsonLdScripts) {
            try {
                String json = script.html();
                // Здесь можно добавить парсинг JSON
                Map<String, Object> data = new HashMap<>();
                data.put("raw", json);
                structuredData.add(data);
            } catch (Exception e) {
                log.warn("Ошибка при парсинге JSON-LD: {}", e.getMessage());
            }
        }

        return structuredData;
    }
}
