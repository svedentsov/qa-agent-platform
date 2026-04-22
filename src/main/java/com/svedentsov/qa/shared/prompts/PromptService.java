package com.svedentsov.qa.shared.prompts;

import com.svedentsov.qa.prompt.api.dto.PromptSummaryDto;
import com.svedentsov.qa.shared.prompts.domain.StoredPrompt;
import com.svedentsov.qa.shared.prompts.domain.StoredPromptRepository;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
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

    public static final String PROMPT_OVERRIDE_CONTEXT_KEY = "PROMPT_OVERRIDES";
    private static final String PROMPT_SUFFIX = "-prompt.ftl";

    private final freemarker.template.Configuration freemarkerConfig;
    private final StoredPromptRepository promptRepository;
    private final Map<String, String> defaultPromptContentCache = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver().getResources("classpath*:/prompts/*.ftl");
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename != null) {
                    String content = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    defaultPromptContentCache.put(filename, content);

                    String baseName = filename.replace(PROMPT_SUFFIX, "").replace(".ftl", "");
                    defaultPromptContentCache.put(baseName, content);
                    defaultPromptContentCache.put(toCamelCase(baseName), content);

                    if (baseName.equals("accessibility-audit")) {
                        defaultPromptContentCache.put("accessibility-auditor", content);
                    }
                    if (baseName.equals("test-case-generation")) {
                        defaultPromptContentCache.put("test-case-generator", content);
                    }
                    if (baseName.equals("plan-correction")) {
                        defaultPromptContentCache.put("planCorrectionPrompt", content);
                    }
                    if (baseName.equals("test-case-detail")) {
                        defaultPromptContentCache.put("testCaseDetailPrompt", content);
                        defaultPromptContentCache.put("test-detail", content);
                    }
                    if (baseName.equals("test-case-draft")) {
                        defaultPromptContentCache.put("test-case-draft-generator", content);
                        defaultPromptContentCache.put("test-draft", content);
                    }
                    if (baseName.equals("test-case-prioritizer")) {
                        defaultPromptContentCache.put("test-case-analyzer", content);
                        defaultPromptContentCache.put("test-prioritizer", content);
                    }
                    if (baseName.equals("test-metrics-analyzer")) {
                        defaultPromptContentCache.put("project-statistics", content);
                        defaultPromptContentCache.put("test-metrics-collector", content);
                    }
                    if (baseName.equals("test-case-bulk-operations")) {
                        defaultPromptContentCache.put("bulk-operations", content);
                    }
                    if (baseName.equals("chat-with-tests")) {
                        defaultPromptContentCache.put("tms-chat", content);
                    }
                    if (baseName.equals("duplicate-detection")) {
                        defaultPromptContentCache.put("similarity", content);
                    }
                    if (baseName.equals("agent-cicd-integration")) {
                        defaultPromptContentCache.put("integration", content);
                    }
                    if (baseName.equals("test-coverage-analyzer")) {
                        defaultPromptContentCache.put("project-analytics", content);
                        defaultPromptContentCache.put("test-gap-analyzer", content);
                    }
                    if (baseName.equals("requirement-extraction")) {
                        defaultPromptContentCache.put("requirement-extractor", content);
                    }
                    if (baseName.equals("traceability-analysis")) {
                        defaultPromptContentCache.put("traceability", content);
                        defaultPromptContentCache.put("test-linker", content);
                    }
                    if (baseName.equals("spec-to-test")) {
                        defaultPromptContentCache.put("spec-to-test-generator", content);
                    }
                    if (baseName.equals("test-scenario")) {
                        defaultPromptContentCache.put("test-scenario-generator", content);
                    }
                    if (baseName.equals("test-scenario-extraction")) {
                        defaultPromptContentCache.put("test-scenario-extractor-agent", content);
                    }
                    if (baseName.equals("architectural-review-synthesizer")) {
                        defaultPromptContentCache.put("architecture-review-synthesizer", content);
                    }
                    if (baseName.equals("autonomous-triage")) {
                        defaultPromptContentCache.put("autonomous-maintenance", content);
                    }
                    if (baseName.equals("bug-analysis")) {
                        defaultPromptContentCache.put("bug-duplicate-detector", content);
                    }
                }
            }
            log.info("Prompt cache initialized with {} keys", defaultPromptContentCache.size());
        } catch (IOException e) {
            log.error("Failed to load default prompts", e);
        }
    }

    public Mono<String> getPromptSource(String templateName) {
        return promptRepository.findById(templateName)
                .map(StoredPrompt::getContent)
                .switchIfEmpty(resolveDefaultPrompt(templateName))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Prompt not found for: " + templateName)));
    }

    private Mono<String> resolveDefaultPrompt(String name) {
        if (defaultPromptContentCache.containsKey(name)) {
            return Mono.just(defaultPromptContentCache.get(name));
        }

        String kebab = toKebabCase(name);
        if (defaultPromptContentCache.containsKey(kebab)) {
            return Mono.just(defaultPromptContentCache.get(kebab));
        }

        String withSuffix = kebab + (kebab.endsWith("-prompt") ? ".ftl" : PROMPT_SUFFIX);
        return Mono.justOrEmpty(defaultPromptContentCache.get(withSuffix));
    }

    public Mono<Void> savePrompt(String name, String content) {
        return promptRepository.findById(name)
                .flatMap(existing -> promptRepository.save(StoredPrompt.forUpdate(name, content)))
                .switchIfEmpty(Mono.defer(() -> promptRepository.save(StoredPrompt.createNew(name, content))))
                .then();
    }

    public Mono<Void> resetPrompt(String name) {
        return promptRepository.deleteById(name);
    }

    public String render(String templateName, Map<String, Object> model) {
        try {
            // Сбрасываем флаг прерывания перед вызовом block(),
            // так как Reactor может кидать исключение если поток помечен как прерванный
            boolean wasInterrupted = Thread.interrupted();
            if (wasInterrupted) {
                log.debug("Сброшен флаг прерывания перед рендерингом промпта {}", templateName);
            }

            String content = getPromptSource(templateName).block();
            if (content == null) {
                throw new IllegalArgumentException("Prompt not found for: " + templateName);
            }
            return renderString(templateName, content, model);
        } catch (Exception e) {
            throw new RuntimeException("Failed to render prompt: " + templateName, e);
        }
    }

    public Mono<String> renderAsync(String templateName, Map<String, Object> model) {
        return Mono.deferContextual(ctx -> {
            if (ctx.hasKey(PROMPT_OVERRIDE_CONTEXT_KEY)) {
                Map<String, String> overrides = ctx.get(PROMPT_OVERRIDE_CONTEXT_KEY);
                if (overrides != null && overrides.containsKey(templateName)) {
                    return Mono.fromCallable(() -> renderString(templateName, overrides.get(templateName), model));
                }
            }
            return getPromptSource(templateName)
                    .flatMap(content -> Mono.fromCallable(() -> renderString(templateName, content, model)))
                    .subscribeOn(Schedulers.boundedElastic());
        });
    }

    public Flux<PromptSummaryDto> getAllPromptsWithContent() {
        return promptRepository.findAll()
                .map(p -> new PromptSummaryDto(p.getName(), p.getContent()))
                .collectMap(PromptSummaryDto::name)
                .flatMapMany(dbMap -> {
                    List<PromptSummaryDto> result = new ArrayList<>(dbMap.values());
                    defaultPromptContentCache.forEach((name, content) -> {
                        if (!dbMap.containsKey(name) && name.endsWith(".ftl")) {
                            result.add(new PromptSummaryDto(name, content));
                        }
                    });
                    return Flux.fromIterable(result).sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
                });
    }

    private String renderString(String name, String content, Map<String, Object> model) throws IOException, TemplateException {
        Template t = new Template(name, new StringReader(content), freemarkerConfig);
        try (StringWriter writer = new StringWriter()) {
            t.process(model, writer);
            return writer.toString();
        }
    }

    private String toCamelCase(String kebab) {
        StringBuilder sb = new StringBuilder();
        boolean nextUpper = false;
        for (char c : kebab.toCharArray()) {
            if (c == '-') nextUpper = true;
            else {
                sb.append(nextUpper ? Character.toUpperCase(c) : c);
                nextUpper = false;
            }
        }
        return sb.toString();
    }

    private String toKebabCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase();
    }
}
