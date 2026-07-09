package com.svedentsov.qa.shared.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("API платформы QA-агентов")
                        .version("1.0.0")
                        .description("""
                                Документация HTTP API платформы QA-агентов: RAG, TMS, AgentOps,
                                оркестрация ИИ-агентов, интеграции, аналитика и эксплуатационные панели.
                                Описания операций, запросов, ответов и схем предназначены для русскоязычных
                                пользователей и разработчиков.
                                """)
                        .license(new License().name("Apache 2.0").url("http://springdoc.org")));
    }
}
