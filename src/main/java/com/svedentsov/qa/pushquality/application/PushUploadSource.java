package com.svedentsov.qa.pushquality.application;

import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import reactor.core.publisher.Flux;

/** HTTP-neutral multipart projection consumed by the application. */
public record PushUploadSource(
        String filename,
        Publisher<DataBuffer> content
) {

    public PushUploadSource {
        content = content == null ? Flux.empty() : content;
    }
}
