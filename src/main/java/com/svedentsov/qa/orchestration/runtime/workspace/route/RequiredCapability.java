package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.Locale;

/**
 * Стабильная ссылка шага маршрута на требуемую возможность среды.
 */
public record RequiredCapability(
    String id,
    int version,
    AgentCapabilityType type,
    boolean externalIntegration,
    boolean writeScope
) {
    public RequiredCapability {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Нужно указать стабильный id возможности маршрута");
        }
        if (version < 1) {
            throw new IllegalArgumentException("Версия возможности маршрута должна быть положительной");
        }
        if (type == null) {
            throw new IllegalArgumentException("Нужно указать тип возможности маршрута");
        }
        id = id.trim().toLowerCase(Locale.ROOT);
    }

    public String versionedId() {
        return id + "@" + version;
    }
}
