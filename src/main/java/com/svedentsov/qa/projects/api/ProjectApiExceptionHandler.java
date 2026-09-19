package com.svedentsov.qa.projects.api;

import com.svedentsov.qa.projects.application.ProjectInUseException;
import com.svedentsov.qa.projects.application.ProjectNameConflictException;
import com.svedentsov.qa.projects.application.ProjectValidationException;
import com.svedentsov.qa.projects.application.ProjectVersionConflictException;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stable Problem Details-like responses for the canonical project API. */
@Order(0)
@RestControllerAdvice(assignableTypes = ProjectCatalogController.class)
public final class ProjectApiExceptionHandler {

    @ExceptionHandler(NotFoundException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> notFound(
            NotFoundException ignored
    ) {
        return response(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND",
                "Проект не найден", Map.of(), List.of());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> forbidden(
            AccessDeniedException ignored
    ) {
        return response(HttpStatus.FORBIDDEN, "PROJECT_ACTION_FORBIDDEN",
                "Недостаточно прав для операции с проектом", Map.of(), List.of());
    }

    @ExceptionHandler(ProjectNameConflictException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> nameConflict(
            ProjectNameConflictException ignored
    ) {
        return response(HttpStatus.CONFLICT, "PROJECT_NAME_CONFLICT",
                "Проект с таким названием уже существует", Map.of(), List.of());
    }

    @ExceptionHandler(ProjectVersionConflictException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> versionConflict(
            ProjectVersionConflictException ignored
    ) {
        return response(HttpStatus.CONFLICT, "PROJECT_VERSION_CONFLICT",
                "Проект изменился. Обновите карточку и повторите действие",
                Map.of(), List.of());
    }

    @ExceptionHandler(ProjectInUseException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> inUse(
            ProjectInUseException exception
    ) {
        return response(HttpStatus.CONFLICT, "PROJECT_IN_USE",
                "Проект используется и не может быть удалён", Map.of(),
                exception.blockers());
    }

    @ExceptionHandler(ProjectValidationException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> validation(
            ProjectValidationException ignored
    ) {
        return response(HttpStatus.BAD_REQUEST, "PROJECT_VALIDATION_FAILED",
                "Проверьте поля проекта", Map.of(), List.of());
    }

    @ExceptionHandler(WebExchangeBindException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> binding(
            WebExchangeBindException exception
    ) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getFieldErrors().forEach(error ->
                fields.putIfAbsent(error.getField(), "Некорректное значение поля"));
        return response(HttpStatus.BAD_REQUEST, "PROJECT_VALIDATION_FAILED",
                "Проверьте поля проекта", fields, List.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> constraint(
            DataIntegrityViolationException ignored
    ) {
        return response(HttpStatus.CONFLICT, "PROJECT_IN_USE",
                "Проект используется и не может быть удалён", Map.of(), List.of());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<ProjectProblemResponse>> illegalArgument(
            IllegalArgumentException ignored
    ) {
        return response(HttpStatus.BAD_REQUEST, "PROJECT_VALIDATION_FAILED",
                "Проверьте поля проекта", Map.of(), List.of());
    }

    private Mono<ResponseEntity<ProjectProblemResponse>> response(
            HttpStatus status,
            String code,
            String detail,
            Map<String, String> fields,
            List<ProjectDeletionBlocker> blockers
    ) {
        ProjectProblemResponse body = new ProjectProblemResponse(
                "about:blank",
                status.getReasonPhrase(),
                status.value(),
                code,
                detail,
                fields,
                blockers
        );
        return Mono.just(ResponseEntity.status(status).body(body));
    }

    public record ProjectProblemResponse(
            String type,
            String title,
            int status,
            String code,
            String detail,
            Map<String, String> fields,
            List<ProjectDeletionBlocker> blockers
    ) {
        public ProjectProblemResponse {
            fields = Map.copyOf(fields == null ? Map.of() : fields);
            blockers = List.copyOf(blockers == null ? List.of() : blockers);
        }
    }
}
