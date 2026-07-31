package com.svedentsov.qa.shared.llm;

import reactor.core.publisher.Mono;

import java.util.List;

/** Narrow, prompt-free read boundary for locally installed model metadata. */
public interface LocalModelManifestReader {

    Mono<List<ModelManifest>> readLocalModels();

    record ModelManifest(String name, String alias, String digest) { }
}
