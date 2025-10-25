package com.example.ragollama.documentation;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.QaAgent;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.io.StringWriter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Сервис для автоматической генерации Markdown-документации на основе
 * интроспекции Spring-бинов AI-агентов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentationGeneratorService {

    private final ObjectProvider<List<QaAgent>> agentsProvider;
    private final freemarker.template.Configuration freemarkerConfig;

    /**
     * Генерирует полный каталог агентов в формате Markdown.
     *
     * @return {@link Mono}, содержащий сгенерированную документацию.
     */
    public Mono<String> generateAgentsMarkdown() {
        // Выполняем потенциально блокирующие операции на отдельном планировщике
        return Mono.fromCallable(() -> {
            List<QaAgent> allAgents = agentsProvider.getIfAvailable(List::of);

            Map<AgentLevel, List<AgentDocInfo>> groupedAgents = allAgents.stream()
                    .map(AgentDocInfo::new)
                    .collect(Collectors.groupingBy(AgentDocInfo::level));

            // Сортируем агентов внутри каждой группы по имени
            groupedAgents.forEach((level, list) -> list.sort(Comparator.comparing(AgentDocInfo::name)));

            Map<String, Object> model = Map.of(
                    "l6_agents", groupedAgents.getOrDefault(AgentLevel.L6, List.of()),
                    "l5_agents", groupedAgents.getOrDefault(AgentLevel.L5, List.of()),
                    "l4_agents", groupedAgents.getOrDefault(AgentLevel.L4, List.of()),
                    "l3_agents", groupedAgents.getOrDefault(AgentLevel.L3, List.of()),
                    "l2_agents", groupedAgents.getOrDefault(AgentLevel.L2, List.of())
            );

            try {
                Template template = freemarkerConfig.getTemplate("agents-md-template.ftl");
                StringWriter writer = new StringWriter();
                template.process(model, writer);
                return writer.toString();
            } catch (IOException | TemplateException e) {
                log.error("Ошибка при генерации документации агентов", e);
                throw new RuntimeException(e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    /**
     * DTO для передачи данных об агенте в шаблон.
     */
    public record AgentDocInfo(String name, String description, AgentLevel level, boolean requiresApproval) {
        /**
         * Конструктор для создания DTO из бина агента.
         *
         * @param agent бин QaAgent.
         */
        public AgentDocInfo(QaAgent agent) {
            this(
                    agent.getName(),
                    agent.getDescription(),
                    getAgentLevel(agent),
                    agent.requiresApproval()
            );
        }

        private static AgentLevel getAgentLevel(QaAgent agent) {
            AgentMetadata metadata = agent.getClass().getAnnotation(AgentMetadata.class);
            return (metadata != null) ? metadata.level() : AgentLevel.L2; // L2 по умолчанию для агентов без аннотации
        }
    }
}
