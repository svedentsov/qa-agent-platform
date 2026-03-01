package com.example.ragollama.agent.integrations.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseGeneratorAgent;
import com.example.ragollama.crawler.confluence.ConfluenceProperties;
import com.example.ragollama.crawler.confluence.tool.ConfluenceApiClient;
import com.example.ragollama.crawler.confluence.tool.ConfluenceToMarkdownConverter;
import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class ConfluenceFetcherAgent implements ToolAgent {

    private final ConfluenceApiClient confluenceApiClient;
    private final ConfluenceProperties properties;
    private final ConfluenceToMarkdownConverter markdownConverter;

    @Override
    public String getName() {
        return "confluence-fetcher";
    }

    @Override
    public String getDescription() {
        return "Скачивает содержимое страницы Confluence и конвертирует его в Markdown для анализа.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("pageId");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String pageId = (String) context.payload().get("pageId");
        log.info("Запуск извлечения требований со страницы Confluence ID: {}", pageId);

        return confluenceApiClient.getPage(properties.baseUrl(), properties.apiUser(), properties.apiToken(), pageId)
                .map(pageDto -> {
                    if (pageDto.body() == null || pageDto.body().storage() == null) {
                        throw new ProcessingException("Страница Confluence не содержит контента: " + pageId);
                    }

                    String markdown = markdownConverter.convert(pageDto.body().storage().value());
                    String contextHeader = String.format("# Требования из Confluence: %s\n\n", pageDto.title());
                    String fullRequirements = contextHeader + markdown;

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Требования успешно загружены из Confluence: " + pageDto.title(),
                            Map.of(
                                    TestCaseGeneratorAgent.REQUIREMENTS_KEY, fullRequirements,
                                    "sourceTitle", pageDto.title(),
                                    "sourceUrl", pageDto.links().webui()
                            )
                    );
                })
                .onErrorMap(e -> new ProcessingException("Ошибка при загрузке страницы из Confluence", e));
    }
}
