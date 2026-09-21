package com.svedentsov.qa.tms.agent.api.controller;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.projects.api.ProjectDeletionBlocker;
import com.svedentsov.qa.projects.application.ProjectInUseException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.http.HttpStatus;

import java.util.UUID;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AgentExceptionHandlerTest {

    private final AgentExceptionHandler handler = new AgentExceptionHandler();

    @Test
    void shouldMapIllegalArgumentToBadRequest() {
        IllegalArgumentException exception = new IllegalArgumentException("Invalid UUID value");
        ResponseEntity<AgentResult> response = handler.handleIllegalArgument(exception).block();

        assertNotNull(response);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation-error", response.getBody().agentName());
        assertEquals("Invalid UUID value", response.getBody().summary());
    }

    @Test
    void shouldMapProjectInUseToConflictWithCodeAndBlockers() {
        ProjectDeletionBlocker blocker = ProjectDeletionBlocker.of("TESTING", 2L);
        ResponseEntity<AgentResult> response = handler.handleProjectInUse(
                new ProjectInUseException(List.of(blocker))).block();

        assertNotNull(response);
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("PROJECT_IN_USE", response.getBody().agentName());
        assertEquals(AgentResult.Status.FAILURE, response.getBody().status());
        assertEquals("Проект используется и не может быть удалён", response.getBody().summary());
        assertEquals("PROJECT_IN_USE", response.getBody().details().get("code"));
        assertEquals(List.of(blocker), response.getBody().details().get("blockers"));
    }

    @Test
    void shouldMapTypeMismatchToBadRequest() {
        MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                "not-a-uuid", UUID.class, "projectId", null, new IllegalArgumentException("bad")
        );
        ResponseEntity<AgentResult> response = handler.handleTypeMismatch(exception).block();

        assertNotNull(response);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation-error", response.getBody().agentName());
        assertEquals("Invalid value 'not-a-uuid' for parameter 'projectId'. Expected UUID.", response.getBody().summary());
    }

    @Test
    void shouldMapBindExceptionToBadRequest() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
        bindingResult.addError(new FieldError("request", "projectId", "must be valid"));
        BindException exception = new BindException(bindingResult);

        ResponseEntity<AgentResult> response = handler.handleBindException(exception).block();

        assertNotNull(response);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation-error", response.getBody().agentName());
        assertEquals("projectId: must be valid", response.getBody().summary());
    }

    @Test
    void shouldMapServerWebInputToBadRequest() {
        ResponseEntity<AgentResult> response = handler.handleServerWebInput(
                new ServerWebInputException("Malformed body")
        ).block();

        assertNotNull(response);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation-error", response.getBody().agentName());
        assertEquals("Invalid request input: Malformed body", response.getBody().summary());
    }

    @Test
    void shouldMapUnknownExceptionToInternalError() {
        ResponseEntity<AgentResult> response = handler.handleGeneric(new RuntimeException("boom")).block();

        assertNotNull(response);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("internal-error", response.getBody().agentName());
    }
}
