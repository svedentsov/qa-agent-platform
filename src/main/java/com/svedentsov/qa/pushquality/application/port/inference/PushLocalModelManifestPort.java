package com.svedentsov.qa.pushquality.application.port.inference;

import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Prompt-free inventory of models available to the configured host runtime.
 */
public interface PushLocalModelManifestPort {

    Mono<List<ModelManifest>> readLocalModels();

    record ModelManifest(String name, String alias, String digest) {
    }
}
