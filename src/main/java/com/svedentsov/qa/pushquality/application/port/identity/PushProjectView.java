package com.svedentsov.qa.pushquality.application.port.identity;

import java.util.Objects;
import java.util.UUID;

/**
 * The project fields required by Push Quality after platform visibility filtering.
 */
public record PushProjectView(UUID id, String name) {

    public PushProjectView {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
