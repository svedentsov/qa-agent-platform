package com.svedentsov.qa.shared.llm;

import com.svedentsov.qa.shared.config.domain.SystemSettingsRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LlmRouterServiceTest {

    private final OllamaModelManager ollamaModelManager = mock(OllamaModelManager.class);
    private final SystemSettingsRepository settingsRepository = mock(SystemSettingsRepository.class);

    @Test
    void resolvesExactLatestTagWithoutFallback() {
        LlmRouterService.LlmProperties properties = new LlmRouterService.LlmProperties();
        properties.setFallbackModel("gpt-oss:20b");
        EnumMap<ModelCapability, String> models = new EnumMap<>(ModelCapability.class);
        models.put(ModelCapability.FAST_RELIABLE, "gpt-oss:latest");
        properties.setModels(models);

        when(settingsRepository.findById("app.llm.models.FAST_RELIABLE")).thenReturn(Mono.empty());
        when(ollamaModelManager.getAvailableModels()).thenReturn(Mono.just(
                OllamaModelManager.modelAliases("gpt-oss:latest")
        ));

        LlmRouterService router = new LlmRouterService(properties, ollamaModelManager, settingsRepository);

        assertThat(router.getModelFor(ModelCapability.FAST_RELIABLE).block())
                .isEqualTo("gpt-oss:latest");
    }

    @Test
    void configuredModelCanCoverEveryCapabilityRoute() {
        String pinnedModel = "gpt-oss:latest";
        LlmRouterService.LlmProperties properties = new LlmRouterService.LlmProperties();
        properties.setFallbackModel(pinnedModel);
        EnumMap<ModelCapability, String> models = new EnumMap<>(ModelCapability.class);
        for (ModelCapability capability : ModelCapability.values()) {
            models.put(capability, pinnedModel);
            when(settingsRepository.findById("app.llm.models." + capability.name())).thenReturn(Mono.empty());
        }
        properties.setModels(models);

        Set<String> availableModelAliases = OllamaModelManager.modelAliases(pinnedModel);
        when(ollamaModelManager.getAvailableModels()).thenReturn(Mono.just(availableModelAliases));

        LlmRouterService router = new LlmRouterService(properties, ollamaModelManager, settingsRepository);

        for (ModelCapability capability : ModelCapability.values()) {
            assertThat(router.getModelFor(capability).block())
                    .as("route for %s", capability)
                    .isEqualTo(pinnedModel);
        }
    }
}
