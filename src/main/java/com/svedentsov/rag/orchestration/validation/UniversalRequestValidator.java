package com.svedentsov.rag.orchestration.validation;

import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

public class UniversalRequestValidator implements ConstraintValidator<ValidRequestPayload, UniversalRequest> {

    @Override
    public boolean isValid(UniversalRequest request, ConstraintValidatorContext context) {
        if (request == null) {
            return true;
        }

        boolean hasQuery = StringUtils.hasText(request.query());
        boolean hasContext = StringUtils.hasText(request.context());
        boolean hasFiles = !CollectionUtils.isEmpty(request.fileIds());
        boolean hasKnowledgePages = !CollectionUtils.isEmpty(request.knowledgePageIds());

        return hasQuery || hasContext || hasFiles || hasKnowledgePages;
    }
}
