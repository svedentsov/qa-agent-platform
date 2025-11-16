package com.example.ragollama.documentation;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.registry.AgentRegistryService;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    private final AgentRegistryService agentRegistryService;
    private final freemarker.template.Configuration freemarkerConfig;

    /**
     * Асинхронно генерирует полный каталог агентов в формате Markdown.
     * <p>
     * Метод выполняет следующие шаги:
     * <ol>
     *     <li>Получает список всех зарегистрированных агентов из {@link AgentRegistryService}.</li>
     *     <li>Преобразует их в DTO {@link AgentDocInfo}, извлекая метаданные.</li>
     *     <li>Группирует агентов по их иерархическому уровню (L2-L6).</li>
     *     <li>Сортирует агентов внутри каждой группы по имени для консистентности.</li>
     *     <li>Передает сгруппированные данные в шаблон FreeMarker для рендеринга.</li>
     * </ol>
     * Вся ресурсоемкая работа выполняется на отдельном планировщике, чтобы не блокировать основной event loop.
     *
     * @return {@link Mono}, содержащий сгенерированную документацию в виде строки.
     */
    public Mono<String> generateAgentsMarkdown() {
        return Mono.fromCallable(() -> {
                    log.info("Запуск генерации Markdown-каталога для {} агентов...", agentRegistryService.getAllAgents().size());

                    Map<AgentLevel, List<AgentDocInfo>> groupedAgents = agentRegistryService.getAllAgents().stream()
                            .map(definition -> new AgentDocInfo(
                                    definition.name(),
                                    definition.description(),
                                    definition.level(),
                                    agentRegistryService.getAgent(definition.name()).map(QaAgent::requiresApproval).orElse(false)
                            ))
                            .collect(Collectors.groupingBy(AgentDocInfo::level));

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
                        log.info("Markdown-каталог агентов успешно сгенерирован.");
                        return writer.toString();
                    } catch (IOException | TemplateException e) {
                        log.error("Критическая ошибка при генерации документации агентов", e);
                        throw new RuntimeException(e);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    /**
     * DTO для передачи данных об агенте в шаблон FreeMarker.
     * <p>
     * Этот record является частью внутреннего контракта между сервисом генерации
     * и шаблонизатором.
     *
     * @param name             Имя агента.
     * @param description      Описание.
     * @param level            Иерархический уровень.
     * @param requiresApproval Требует ли агент утверждения человеком.
     */
    public record AgentDocInfo(String name, String description, AgentLevel level, boolean requiresApproval) {
    }
}
