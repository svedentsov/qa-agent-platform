package com.svedentsov.qa.orchestration.runtime.source.ingestion.upload;

import reactor.core.publisher.Mono;

public interface FileSourceUploadWriter {

    Mono<FileSourceUploadReceipt> register(FileSourceUploadRegistration registration);
}
