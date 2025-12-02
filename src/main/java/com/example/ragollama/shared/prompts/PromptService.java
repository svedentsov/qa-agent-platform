package com.example.ragollama.shared.prompts;

import com.example.ragollama.documentation.dto.PromptSummaryDto;
import com.example.ragollama.shared.prompts.domain.StoredPrompt;
import com.example.ragollama.shared.prompts.domain.StoredPromptRepository;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сервис для управления и рендеринга промптов.
 * <p>
 * Поддерживает загрузку из файлов, БД и динамическое переопределение
 * через Reactor Context (для A/B тестирования).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromptService {

    /**
     * Ключ для хранения переопределений промптов в Reactor Context.
     * Значение должно быть типа Map<String, String>.
     */
    public static final String PROMPT_OVERRIDE_CONTEXT_KEY = "PROMPT_OVERRIDES";

    private final freemarker.template.Configuration freemarkerConfig;
    private final StoredPromptRepository promptRepository;

    // Кэш контента дефолтных промптов: Имя файла -> Текст промпта
    private final Map<String, String> defaultPromptContentCache = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        log.info("Инициализация PromptService. Сканирование шаблонов...");
        try {
            ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath*:/prompts/*.ftl");
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename != null) {
                    try {
                        String content = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                        defaultPromptContentCache.put(filename, content);
                    } catch (IOException e) {
                        log.warn("Не удалось прочитать файл шаблона: {}", filename, e);
                    }
                }
            }
            log.info("Автоматически обнаружено и закэшировано {} шаблонов.", defaultPromptContentCache.size());
        } catch (IOException e) {
            log.error("Критическая ошибка при сканировании папки prompts", e);
        }
    }

    /**
     * Возвращает список имен промптов (имена файлов).
     */
    public Flux<String> getAllPromptNames() {
        Flux<String> defaults = Flux.fromIterable(defaultPromptContentCache.keySet());
        return promptRepository.findAll()
                .map(StoredPrompt::getName)
                .onErrorResume(e -> Flux.empty())
                .mergeWith(defaults)
                .distinct()
                .sort();
    }

    /**
     * Возвращает DTO с именем и контентом для ВСЕХ промптов.
     */
    public Flux<PromptSummaryDto> getAllPromptsWithContent() {
        return promptRepository.findAll()
                .map(stored -> new PromptSummaryDto(stored.getName(), stored.getContent()))
                .collectMap(PromptSummaryDto::name)
                .flatMapMany(dbPromptsMap -> {
                    List<PromptSummaryDto> result = new ArrayList<>(dbPromptsMap.values());
                    defaultPromptContentCache.forEach((name, content) -> {
                        if (!dbPromptsMap.containsKey(name)) {
                            result.add(new PromptSummaryDto(name, content));
                        }
                    });
                    return Flux.fromIterable(result)
                            .sort((p1, p2) -> p1.name().compareToIgnoreCase(p2.name()));
                });
    }

    /**
     * Получает контент промпта асинхронно.
     */
    public Mono<String> getPromptSource(String templateName) {
        String resolvedName = resolveTemplateName(templateName);
        return promptRepository.findById(resolvedName)
                .map(StoredPrompt::getContent)
                .switchIfEmpty(Mono.defer(() -> {
                    String cachedContent = defaultPromptContentCache.get(resolvedName);
                    if (cachedContent != null) {
                        return Mono.just(cachedContent);
                    }
                    return Mono.error(new IllegalArgumentException("Промпт не найден: " + resolvedName));
                }));
    }

    /**
     * Рендерит промпт асинхронно с поддержкой переопределений из контекста.
     *
     * @param templateName Имя шаблона.
     * @param model        Данные для подстановки.
     * @return Mono со строкой отрендеренного промпта.
     */
    public Mono<String> renderAsync(String templateName, Map<String, Object> model) {
        String resolvedName = resolveTemplateName(templateName);

        return Mono.deferContextual(ctx -> {
            // 1. Проверяем Reactor Context на наличие переопределений (A/B тесты)
            if (ctx.hasKey(PROMPT_OVERRIDE_CONTEXT_KEY)) {
                Map<String, String> overrides = ctx.get(PROMPT_OVERRIDE_CONTEXT_KEY);
                if (overrides != null && overrides.containsKey(resolvedName)) {
                    String overrideContent = overrides.get(resolvedName);
                    log.debug("Используется override для промпта '{}' из контекста.", resolvedName);
                    return Mono.fromCallable(() -> renderString(resolvedName, overrideContent, model));
                }
            }

            // 2. Если переопределений нет, берем из БД или кэша
            return getPromptSource(resolvedName)
                    .flatMap(content -> Mono.fromCallable(() -> renderString(resolvedName, content, model)))
                    .subscribeOn(Schedulers.boundedElastic());
        });
    }

    public Mono<Void> savePrompt(String name, String content) {
        String resolvedName = resolveTemplateName(name);
        return promptRepository.findById(resolvedName)
                .flatMap(existing -> promptRepository.save(StoredPrompt.forUpdate(resolvedName, content)))
                .switchIfEmpty(Mono.defer(() -> promptRepository.save(StoredPrompt.createNew(resolvedName, content))))
                .then();
    }

    public Mono<Void> resetPrompt(String name) {
        return promptRepository.deleteById(resolveTemplateName(name));
    }

    // --- Helpers ---

    /**
     * Умное разрешение имени шаблона для поддержки legacy-кода.
     * Если передан `agentRouter` (camelCase), пытается найти `agent-router-prompt.ftl` или `agent-router.ftl`.
     */
    private String resolveTemplateName(String inputName) {
        if (defaultPromptContentCache.containsKey(inputName)) return inputName;
        if (inputName.endsWith(".ftl")) return inputName;
        String kebab = toKebabCase(inputName);
        String withPromptSuffix = kebab + "-prompt.ftl";
        if (defaultPromptContentCache.containsKey(withPromptSuffix)) return withPromptSuffix;
        String simpleSuffix = kebab + ".ftl";
        if (defaultPromptContentCache.containsKey(simpleSuffix)) return simpleSuffix;
        return withPromptSuffix;
    }

    private String renderString(String name, String content, Map<String, Object> model) throws IOException, TemplateException {
        Template t = new Template(name, new StringReader(content), freemarkerConfig);
        try (StringWriter writer = new StringWriter()) {
            t.process(model, writer);
            return writer.toString();
        }
    }

    private String toKebabCase(String camelCase) {
        if (camelCase == null) return "";
        return camelCase.replaceAll("([a-z])([A-Z]+)", "$1-$2").toLowerCase();
    }
}
