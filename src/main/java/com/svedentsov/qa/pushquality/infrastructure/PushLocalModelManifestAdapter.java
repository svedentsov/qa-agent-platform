package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.inference.PushLocalModelManifestPort;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

/**
 * Maps the host model inventory into the Push Quality-owned port.
 */
@Component
public final class PushLocalModelManifestAdapter implements PushLocalModelManifestPort {

    private final LocalModelManifestReader hostReader;

    public PushLocalModelManifestAdapter(LocalModelManifestReader hostReader) {
        this.hostReader = Objects.requireNonNull(hostReader, "hostReader");
    }

    @Override
    public Mono<List<ModelManifest>> readLocalModels() {
        return hostReader.readLocalModels().map(models -> models == null
            ? List.of()
            : models.stream()
            .filter(Objects::nonNull)
            .map(model -> new ModelManifest(
                model.name(), model.alias(), model.digest()
            ))
            .toList());
    }
}
