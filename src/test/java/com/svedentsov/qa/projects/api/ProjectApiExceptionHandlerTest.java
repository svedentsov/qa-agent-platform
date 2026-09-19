package com.svedentsov.qa.projects.api;

import com.svedentsov.qa.projects.application.ProjectInUseException;
import com.svedentsov.qa.projects.application.ProjectVersionConflictException;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.support.WebExchangeBindException;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProjectApiExceptionHandlerTest {

    private final ProjectApiExceptionHandler handler =
            new ProjectApiExceptionHandler();

    @Test
    void safe404UsesStableShapeAndDoesNotExposeExceptionMessage() {
        String internalProjectIdentifier = "internal-project-identifier";

        StepVerifier.create(handler.notFound(
                        new NotFoundException(internalProjectIdentifier)))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    ProjectApiExceptionHandler.ProjectProblemResponse body =
                            response.getBody();
                    assertThat(body).isNotNull();
                    assertThat(body.code()).isEqualTo("PROJECT_NOT_FOUND");
                    assertThat(body.detail()).isEqualTo("Проект не найден");
                    assertThat(body.detail()).doesNotContain(internalProjectIdentifier);
                    assertThat(body.fields()).isEmpty();
                    assertThat(body.blockers()).isEmpty();
                })
                .verifyComplete();
    }

    @Test
    void forbiddenUsesStableActionCodeAndEmptySensitiveCollections() {
        StepVerifier.create(handler.forbidden(new AccessDeniedException("internal")))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    ProjectApiExceptionHandler.ProjectProblemResponse body =
                            response.getBody();
                    assertThat(body).isNotNull();
                    assertThat(body.code()).isEqualTo("PROJECT_ACTION_FORBIDDEN");
                    assertThat(body.fields()).isEmpty();
                    assertThat(body.blockers()).isEmpty();
                })
                .verifyComplete();
    }

    @Test
    void versionConflictIs409WithCodeAndEmptyFieldsAndBlockers() {
        StepVerifier.create(handler.versionConflict(
                        new ProjectVersionConflictException()))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    ProjectApiExceptionHandler.ProjectProblemResponse body =
                            response.getBody();
                    assertThat(body).isNotNull();
                    assertThat(body.code()).isEqualTo("PROJECT_VERSION_CONFLICT");
                    assertThat(body.status()).isEqualTo(HttpStatus.CONFLICT.value());
                    assertThat(body.fields()).isEmpty();
                    assertThat(body.blockers()).isEmpty();
                })
                .verifyComplete();
    }

    @Test
    void inUseConflictKeepsSafeBlockerShapeAndNoFieldErrors() {
        ProjectDeletionBlocker blocker = ProjectDeletionBlocker.of("TESTING", 3L);

        StepVerifier.create(handler.inUse(new ProjectInUseException(List.of(blocker))))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    ProjectApiExceptionHandler.ProjectProblemResponse body =
                            response.getBody();
                    assertThat(body).isNotNull();
                    assertThat(body.code()).isEqualTo("PROJECT_IN_USE");
                    assertThat(body.fields()).isEmpty();
                    assertThat(body.blockers()).containsExactly(blocker);
                    assertThat(body.blockers().getFirst().label())
                            .isEqualTo("Тестирование");
                    assertThat(body.blockers().getFirst().count()).isEqualTo(3L);
                })
                .verifyComplete();
    }

    @Test
    void bindingResponseMapsOnlyFieldNamesToGenericValidationMessages() {
        WebExchangeBindException exception = mock(WebExchangeBindException.class);
        when(exception.getFieldErrors()).thenReturn(List.of(
                new FieldError("project", "expectedUpdatedAt", "sensitive detail"),
                new FieldError("project", "expectedUpdatedAt", "another detail"),
                new FieldError("project", "name", "another sensitive detail")));

        StepVerifier.create(handler.binding(exception))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    ProjectApiExceptionHandler.ProjectProblemResponse body =
                            response.getBody();
                    assertThat(body).isNotNull();
                    assertThat(body.code()).isEqualTo("PROJECT_VALIDATION_FAILED");
                    assertThat(body.fields()).containsExactlyInAnyOrderEntriesOf(Map.of(
                            "expectedUpdatedAt", "Некорректное значение поля",
                            "name", "Некорректное значение поля"));
                    assertThat(body.blockers()).isEmpty();
                })
                .verifyComplete();
    }
}
