package com.svedentsov.qa.pushquality.application;

import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import reactor.core.publisher.Flux;

/**
 * HTTP-neutral, bounded content projection consumed by the application.
 * HTTP adapters must provide an in-memory body and metadata separately; this
 * type never carries a multipart part or a client-side file handle.
 */
public record PushUploadSource(
    String filename,
    Publisher<DataBuffer> content
) {

    public PushUploadSource {
        content = content == null ? Flux.empty() : content;
    }
}
