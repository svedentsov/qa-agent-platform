package com.svedentsov.qa.orchestration.validation;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * Описывает вложенный компонент Universal Request Validator, используемый в контуре универсального агентского workflow.
 */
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

        boolean hasRagShape = request.ragOptions() != null || hasFiles || hasKnowledgePages;
        if (hasRagShape && request.ragProjectId() == null) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(
                            "Для RAG-запроса нужен доступный projectId")
                    .addPropertyNode("ragOptions")
                    .addConstraintViolation();
            return false;
        }

        return hasQuery || hasContext || hasFiles || hasKnowledgePages;
    }
}
