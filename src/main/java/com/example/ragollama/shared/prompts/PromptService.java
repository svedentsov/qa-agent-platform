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

@Slf4j
@Service
@RequiredArgsConstructor
public class PromptService {

    private final freemarker.template.Configuration freemarkerConfig;
    private final StoredPromptRepository promptRepository;

    // Кэш контента дефолтных промптов: Имя файла -> Текст промпта
    // Заполняется автоматически при старте сканированием classpath
    private final Map<String, String> defaultPromptContentCache = new ConcurrentHashMap<>();

    // Статический блок с ручной регистрацией УДАЛЕН.

    @PostConstruct
    public void init() {
        log.info("Инициализация PromptService. Сканирование шаблонов...");
        try {
            ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            // Сканируем все .ftl файлы в папке prompts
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
                .onErrorResume(e -> {
                    log.error("Ошибка при чтении промптов из БД", e);
                    return Flux.empty();
                })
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

    @Deprecated
    public String render(String templateName, Map<String, Object> model) {
        return renderAsync(templateName, model).block();
    }

    /**
     * Рендерит промпт асинхронно.
     * Содержит логику обратной совместимости для старых имен (camelCase -> kebab-case-prompt.ftl).
     */
    public Mono<String> renderAsync(String templateName, Map<String, Object> model) {
        String resolvedName = resolveTemplateName(templateName);

        // 1. ThreadLocal override
        String overrideContent = ThreadLocalPromptOverride.getOverride(resolvedName);
        if (overrideContent != null) {
            return Mono.fromCallable(() -> renderString(resolvedName, overrideContent, model));
        }

        // 2. БД или Кэш
        return getPromptSource(resolvedName)
                .flatMap(content -> Mono.fromCallable(() -> renderString(resolvedName, content, model)))
                .subscribeOn(Schedulers.boundedElastic());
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
        // 1. Если точное совпадение есть в кэше - возвращаем
        if (defaultPromptContentCache.containsKey(inputName)) {
            return inputName;
        }

        // 2. Если уже заканчивается на .ftl, но не найдено - возвращаем как есть (возможно, оно в БД)
        if (inputName.endsWith(".ftl")) {
            return inputName;
        }

        // 3. Legacy логика: преобразование camelCase в kebab-case filenames
        String kebab = toKebabCase(inputName);

        // Пробуем вариант с суффиксом -prompt.ftl (наиболее частый)
        String withPromptSuffix = kebab + "-prompt.ftl";
        if (defaultPromptContentCache.containsKey(withPromptSuffix)) {
            return withPromptSuffix;
        }

        // Пробуем просто .ftl
        String simpleSuffix = kebab + ".ftl";
        if (defaultPromptContentCache.containsKey(simpleSuffix)) {
            return simpleSuffix;
        }

        // Если ничего не нашли, возвращаем вариант по умолчанию для поиска в БД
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
