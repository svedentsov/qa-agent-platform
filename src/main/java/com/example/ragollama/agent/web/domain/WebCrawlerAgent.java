package com.example.ragollama.agent.web.domain;

import com.example.ragollama.agent.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class WebCrawlerAgent implements ToolAgent {

    public static final String URL_KEY = "competitorUrl";

    @Override
    public String getName() {
        return "web-crawler";
    }

    @Override
    public String getDescription() {
        return "Извлекает текстовое содержимое веб-страницы по ее URL.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(URL_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String urlString = (String) context.payload().get(URL_KEY);

        if (urlString == null || urlString.isBlank()) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.FAILURE, "URL для скрапинга не предоставлен.", Map.of()));
        }
        return Mono.fromCallable(() -> {
                    log.info("WebCrawlerAgent: запуск скрапинга для URL: {}", urlString);
                    String textContent = Jsoup.connect(urlString).get().text();
                    String summary = "Скрапинг успешно завершен. Извлечено символов: " + textContent.length();
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of("scrapedText", textContent)
                    );
                })
                // Переключаем выполнение блокирующей операции на управляемый пул потоков
                .subscribeOn(Schedulers.boundedElastic())
                // Идиоматичная обработка ошибок в реактивном стиле
                .onErrorResume(e -> {
                    log.error("Ошибка при скрапинге URL: {}", urlString, e);
                    String errorMessage = "Не удалось извлечь контент: " + e.getMessage();
                    return Mono.just(new AgentResult(getName(), AgentResult.Status.FAILURE, errorMessage, Map.of()));
                });
    }
}
