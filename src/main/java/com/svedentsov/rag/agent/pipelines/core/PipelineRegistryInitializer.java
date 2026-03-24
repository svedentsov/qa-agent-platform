package com.svedentsov.rag.agent.pipelines.core;

import com.svedentsov.rag.agent.AgentPipeline;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Инициализатор реестра пайплайнов.
 * Автоматически регистрирует все пайплайны при старте приложения.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PipelineRegistryInitializer {

    private final PipelineRegistryService registryService;
    private final List<AgentPipeline> pipelines;

    @EventListener(ApplicationReadyEvent.class)
    public void registerAllPipelines() {
        log.info("Registering {} pipelines...", pipelines.size());
        pipelines.forEach(registryService::register);
        log.info("Pipeline registration complete. Total: {} pipelines", registryService.count());
    }
}
