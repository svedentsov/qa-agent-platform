package com.svedentsov.qa.web.api.dto;

import com.svedentsov.qa.assistant.contract.AssistantSourceFileStatus;
import com.svedentsov.qa.assistant.contract.AssistantSourceRegistryPort;
import com.svedentsov.qa.assistant.contract.AssistantSourceAccessContext;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import org.springframework.stereotype.Component;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Mono;

import java.util.Objects;

@Component
public class FileResponseAssembler {

    private final AssistantSourceRegistryPort sourceRegistry;

    public FileResponseAssembler(AssistantSourceRegistryPort sourceRegistry) {
        this.sourceRegistry = Objects.requireNonNull(
                sourceRegistry,
                "sourceRegistry"
        );
    }

    public Mono<FileResponse> toResponse(FileMetadata metadata) {
        Objects.requireNonNull(metadata, "metadata");
        return Mono.deferContextual(context -> {
            if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                return Mono.error(new IllegalStateException("Request identity is required"));
            }
            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
            AssistantSourceAccessContext access = new AssistantSourceAccessContext(
                    identity.username(), identity.userId(), identity.projectIds(), identity.tenantIds());
            return JdkFlowAdapter.flowPublisherToFlux(
                            sourceRegistry.findCurrentForFile(metadata.getId(), access))
                    .next()
                    .map(status -> response(metadata, status))
                    .defaultIfEmpty(response(metadata, null));
        });
    }

    private static FileResponse response(FileMetadata metadata, AssistantSourceFileStatus status) {
        return new FileResponse(
                metadata.getId(),
                metadata.getFileName(),
                metadata.getMimeType(),
                metadata.getFileSize() == null ? 0L : metadata.getFileSize(),
                metadata.getCreatedAt(),
                metadata.getUpdatedAt(),
                metadata.getProjectId(),
                metadata.getSpaceId(),
                status == null ? null : status.handle(),
                status == null ? null : status.versionNumber()
        );
    }
}
