package com.example.ragollama.agent.web.domain;

import com.example.ragollama.agent.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

/**
 * AI-агент (L2-инструмент) для извлечения текстового контента с веб-страниц.
 * <p>
 * Этот агент является эталонным примером интеграции блокирующей I/O библиотеки (Jsoup)
 * в полностью реактивное приложение на Spring WebFlux. Для предотвращения блокировки
 * основного пула потоков (event loop), вся блокирующая работа инкапсулируется в
 * {@code Mono.fromCallable} и выполняется на выделенном планировщике {@code Schedulers.boundedElastic()}.
 *
 * @see AgentMetadata
 * @see ToolAgent
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class WebCrawlerAgent implements ToolAgent {

    /**
     * Ключ в AgentContext, по которому агент ищет URL для скрапинга.
     */
    public static final String URL_KEY = "competitorUrl";

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "web-crawler";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Извлекает текстовое содержимое веб-страницы по ее URL.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(URL_KEY);
    }

    /**
     * Асинхронно выполняет извлечение контента с веб-страницы.
     * <p>
     * Вся блокирующая работа выполняется на отдельном пуле потоков, чтобы не
     * влиять на производительность основного event loop. Обработка ошибок
     * инкапсулирована внутри реактивной цепочки.
     *
     * @param context Контекст, содержащий URL в поле {@code competitorUrl}.
     * @return {@link Mono} с результатом операции.
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String urlString = (String) context.payload().get(URL_KEY);

        if (urlString == null || urlString.isBlank()) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.FAILURE, "URL для скрапинга не предоставлен.", Map.of()));
        }

        return Mono.fromCallable(() -> {
                    log.info("WebCrawlerAgent: запуск скрапинга для URL: {}", urlString);

                    // ВАЖНО: Jsoup.connect().get() - это блокирующая I/O операция.
                    // Она должна выполняться внутри fromCallable и на отдельном планировщике.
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
