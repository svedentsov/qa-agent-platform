package com.svedentsov.qa.crawler.web;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.crawler.web.model.CrawlResult;
import com.svedentsov.qa.crawler.web.tool.WebPageFetcher;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebCrawlerAgentTest {

    private final WebPageFetcher fetcher = mock(WebPageFetcher.class);
    private final WebCrawlerAgent agent = new WebCrawlerAgent(fetcher);

    @Test
    void returnsFailureWhenFetcherReportsHttpError() {
        when(fetcher.fetch(eq("http://example.test/error"), any()))
                .thenReturn(Mono.just(CrawlResult.builder()
                        .url("http://example.test/error")
                        .statusCode(500)
                        .metadata(Map.of("error", "boom"))
                        .build()));

        StepVerifier.create(agent.execute(new AgentContext(Map.of("url", "http://example.test/error"))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.summary()).contains("HTTP/status: 500");
                })
                .verifyComplete();
    }

    @Test
    void returnsFailureWhenNoContentWasExtracted() {
        when(fetcher.fetch(eq("http://example.test/empty"), any()))
                .thenReturn(Mono.just(CrawlResult.builder()
                        .url("http://example.test/empty")
                        .statusCode(200)
                        .text("")
                        .title("")
                        .links(List.of())
                        .metadata(Map.of())
                        .build()));

        StepVerifier.create(agent.execute(new AgentContext(Map.of("url", "http://example.test/empty"))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.summary()).contains("текстовое содержимое не извлечено");
                })
                .verifyComplete();
    }

    @Test
    void returnsSuccessWhenTextWasExtracted() {
        when(fetcher.fetch(eq("http://example.test/page"), any()))
                .thenReturn(Mono.just(CrawlResult.builder()
                        .url("http://example.test/page")
                        .statusCode(200)
                        .text("Payment API documentation")
                        .title("Docs")
                        .links(List.of())
                        .metadata(Map.of())
                        .build()));

        StepVerifier.create(agent.execute(new AgentContext(Map.of("url", "http://example.test/page"))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details()).containsEntry("text", "Payment API documentation");
                })
                .verifyComplete();
    }
}
