package com.svedentsov.qa.orchestration.adapter;

import com.svedentsov.qa.assistant.contract.AssistantFileSourceReceipt;
import com.svedentsov.qa.assistant.contract.AssistantFileSourceRegistration;
import com.svedentsov.qa.assistant.contract.AssistantSourceAccessContext;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureCode;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureFactory;
import com.svedentsov.qa.assistant.contract.AssistantSourceFileStatus;
import com.svedentsov.qa.assistant.contract.AssistantSourceHandle;
import com.svedentsov.qa.assistant.contract.AssistantSourceLifecycleStatus;
import com.svedentsov.qa.assistant.contract.AssistantSourceRegistryPort;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceFileStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceFileRetirementService;
import com.svedentsov.qa.orchestration.runtime.source.SourceFileStatusService;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.upload.FileSourceUploadReceipt;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.upload.FileSourceUploadRegistration;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.upload.FileSourceUploadWriter;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Component;
import reactor.adapter.JdkFlowAdapter;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Flow;

/** Adapts the internal source registry to external, storage-safe contracts. */
@Component
final class AssistantSourceAdapter implements AssistantSourceRegistryPort, AssistantSourceFailureFactory {
    private final SourceFileStatusService fileStatusService;
    private final FileSourceUploadWriter uploadWriter;
    private final SourceFileRetirementService retirementService;

    AssistantSourceAdapter(
        SourceFileStatusService fileStatusService,
        FileSourceUploadWriter uploadWriter,
        SourceFileRetirementService retirementService
    ) {
        this.fileStatusService = Objects.requireNonNull(fileStatusService, "fileStatusService");
        this.uploadWriter = Objects.requireNonNull(uploadWriter, "uploadWriter");
        this.retirementService = Objects.requireNonNull(retirementService, "retirementService");
    }

    @Override
    public Flow.Publisher<AssistantSourceFileStatus> findCurrentForFile(
        UUID fileId,
        AssistantSourceAccessContext accessContext
    ) {
        RequestIdentity identity = RequestIdentity.authenticated(
            accessContext.username(), accessContext.userId(),
            List.of(), List.of(), accessContext.projectIds(), accessContext.tenantIds());
        return JdkFlowAdapter.publisherToFlowPublisher(
            fileStatusService.findCurrentForFile(fileId, identity).map(AssistantSourceAdapter::toContract)
        );
    }

    @Override
    public Flow.Publisher<AssistantFileSourceReceipt> register(AssistantFileSourceRegistration registration) {
        FileSourceUploadRegistration upload = new FileSourceUploadRegistration(
            registration.fileId(),
            registration.knowledgePageId(),
            registration.ownerId(),
            registration.displayName(),
            registration.mimeType(),
            registration.projectId(),
            registration.spaceId(),
            registration.storageUri(),
            registration.contentSizeBytes(),
            registration.contentHash(),
            registration.legacyUpdatedAt()
        );
        return JdkFlowAdapter.publisherToFlowPublisher(
            uploadWriter.register(upload).map(AssistantSourceAdapter::toContract)
        );
    }

    @Override
    public Flow.Publisher<Void> retireFile(
        UUID fileId,
        AssistantSourceAccessContext accessContext
    ) {
        RequestIdentity identity = RequestIdentity.authenticated(
            accessContext.username(), accessContext.userId(),
            List.of(), List.of(), accessContext.projectIds(), accessContext.tenantIds());
        return JdkFlowAdapter.publisherToFlowPublisher(
            retirementService.retire(fileId, identity)
        );
    }

    @Override
    public RuntimeException failure(AssistantSourceFailureCode code, UUID sourceId, Throwable cause) {
        return new SourceResolutionException(SourceFailureCode.valueOf(code.name()), sourceId, cause);
    }

    @Override
    public boolean isSourceFailure(Throwable error) {
        return error instanceof SourceResolutionException;
    }

    private static AssistantSourceFileStatus toContract(SourceFileStatus status) {
        return new AssistantSourceFileStatus(toContract(status.handle()), status.versionNumber());
    }

    private static AssistantSourceHandle toContract(SourceHandle handle) {
        return new AssistantSourceHandle(
            handle.sourceId(),
            handle.versionId(),
            handle.displayName(),
            handle.aliases(),
            handle.contentHash(),
            handle.mimeType(),
            handle.size(),
            AssistantSourceLifecycleStatus.valueOf(handle.status().name()),
            handle.failureCode() == null ? null : AssistantSourceFailureCode.valueOf(handle.failureCode().name()),
            handle.failureMessage(),
            handle.createdAt(),
            handle.readyAt()
        );
    }

    private static AssistantFileSourceReceipt toContract(FileSourceUploadReceipt receipt) {
        return new AssistantFileSourceReceipt(
            receipt.receiptId(),
            receipt.fileId(),
            receipt.knowledgePageId(),
            receipt.sourceId(),
            receipt.versionId(),
            receipt.versionNumber(),
            receipt.extractionEventId(),
            receipt.storageUri(),
            receipt.mimeType(),
            receipt.contentHash(),
            receipt.contentSizeBytes(),
            receipt.createdAt(),
            receipt.newlyCreated()
        );
    }
}
