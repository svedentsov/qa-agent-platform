package com.example.ragollama.shared.prompts;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@UtilityClass
public class ThreadLocalPromptOverride {

    private static final ThreadLocal<Map<String, String>> OVERRIDES = ThreadLocal.withInitial(ConcurrentHashMap::new);

    public void setOverride(String promptName, String content) {
        OVERRIDES.get().put(promptName, content);
        log.warn("Установлено временное переопределение для промпта '{}' в текущем потоке.", promptName);
    }

    public String getOverride(String promptName) {
        return OVERRIDES.get().get(promptName);
    }

    public void clear() {
        if (!OVERRIDES.get().isEmpty()) {
            log.warn("Очистка временных переопределений промптов для текущего потока.");
            OVERRIDES.remove();
        }
    }
}