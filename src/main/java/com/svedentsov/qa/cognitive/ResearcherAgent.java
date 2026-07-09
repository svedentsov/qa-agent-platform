package com.svedentsov.qa.cognitive;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.crawler.web.WebCrawlerAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"research", "web-search", "information-retrieval"})
@RequiredArgsConstructor
public class ResearcherAgent implements ToolAgent {

    private final ObjectProvider<AgentPipelineExecutionService> orchestratorProvider;

    @Override
    public String getName() {
        return "researcher";
    }

    @Override
    public String getDescription() {
        return "Ищет ответы на исследовательские вопросы во внешних источниках (веб).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("research_question") && context.payload().containsKey("search_url");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String question = (String) context.payload().get("research_question");
        String url = (String) context.payload().get("search_url");
        log.info("ResearcherAgent: начинаю исследование по вопросу '{}', используя URL: {}", question, url);

        AgentContext crawlerContext = new AgentContext(Map.of(WebCrawlerAgent.URL_KEY, url));

        return orchestratorProvider.getObject().runSingleAgent("web-crawler", crawlerContext)
                .map(crawlerResult -> {
                    Map<String, Object> details = new java.util.HashMap<>(crawlerResult.details());
                    details.put("original_question", question);
                    details.put("source_url", url);
                    if (details.containsKey("scrapedText")) {
                        details.put("text_content", details.remove("scrapedText"));
                    }

                    return new AgentResult(
                            getName(),
                            crawlerResult.status(),
                            crawlerResult.summary(),
                            details
                    );
                });
    }
}
