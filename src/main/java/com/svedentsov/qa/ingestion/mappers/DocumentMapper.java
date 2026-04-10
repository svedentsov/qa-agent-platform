package com.svedentsov.qa.ingestion.mappers;

import com.svedentsov.qa.ingestion.api.dto.DocumentIngestionRequest;
import com.svedentsov.qa.ingestion.domain.model.DocumentJob;
import com.svedentsov.qa.ingestion.domain.model.JobStatus;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Component
public class DocumentMapper {

    public DocumentJob toNewDocumentJob(DocumentIngestionRequest request) {
        Map<String, Object> finalMetadata = new HashMap<>();
        Optional.ofNullable(request.metadata()).ifPresent(finalMetadata::putAll);
        Optional.ofNullable(request.versionMetadata()).ifPresent(finalMetadata::putAll);

        finalMetadata.put("isPublic", request.isPublic());
        if (request.allowedRoles() != null && !request.allowedRoles().isEmpty()) {
            finalMetadata.put("allowedRoles", request.allowedRoles());
        }

        return DocumentJob.builder()
                .sourceName(request.sourceName())
                .textContent(request.text())
                .status(JobStatus.PENDING)
                .metadata(finalMetadata)
                .build();
    }
}
