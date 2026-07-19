package com.svedentsov.qa.orchestration.handlers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantModelTaskPort;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.orchestration.model.AssistantModelTaskService;
import com.svedentsov.qa.shared.llm.OllamaManagementService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PullModelHandlerBoundaryTest {
    private final TaskLifecycleService lifecycle = mock(TaskLifecycleService.class);
    private final AssistantTaskEventPort taskEvents = mock(AssistantTaskEventPort.class);
    private final AssistantModelTaskService handler = new AssistantModelTaskService(
        mock(OllamaManagementService.class), new ObjectMapper(), lifecycle, taskEvents,
        mock(BackgroundAuthorizationService.class));

    @Test
    void translatesEveryKnownStatusAndPreservesUnknownText() {
        assertThat(translate(null)).isEmpty();
        assertThat(translate("pulling manifest")).isNotEqualTo("pulling manifest");
        assertThat(translate("VERIFYING digest")).isNotEqualTo("VERIFYING digest");
        assertThat(translate("writing manifest")).isNotEqualTo("writing manifest");
        assertThat(translate("success")).isNotEqualTo("success");
        assertThat(translate("waiting")).isEqualTo("waiting");
    }

    @Test
    void formatsBytesAcrossEveryUnitAndCapsAtTerabytes() {
        assertThat(format(0)).isEqualTo("0 B/s");
        assertThat(format(1_023)).isEqualTo("1023 B/s");
        assertThat(format(1_024)).contains("KB/s");
        assertThat(format(1_048_576)).contains("MB/s");
        assertThat(format(1_073_741_824L)).contains("GB/s");
        assertThat(format(1_099_511_627_776L)).contains("TB/s");
        assertThat(format(Long.MAX_VALUE)).contains("TB/s");
    }

    @Test
    void speedSamplingResetsOnFirstDigestChangeAndBackwardProgress() {
        UUID task = UUID.randomUUID();
        assertThat(speed(task, progress("digest-a", 100L))).isZero();
        assertThat(speed(task, progress("digest-b", 200L))).isZero();
        assertThat(speed(task, progress("digest-b", 100L))).isZero();
        long forward = speed(task, progress("digest-b", 10_000L));
        assertThat(forward).isNotNegative();
    }

    @Test
    void progressChunksEmitDetailedOrFriendlyUpdatesAndIgnoreMalformedJson() {
        UUID task = UUID.randomUUID();
        process("{\"status\":\"pulling\",\"digest\":\"d\",\"total\":100,\"completed\":25}", task);
        process("{\"status\":\"verifying sha256 digest\"}", task);
        process("{\"status\":\"waiting\",\"total\":0,\"completed\":0}", task);
        process("{", task);
        verify(taskEvents, atLeastOnce()).emit(eq(task), org.mockito.ArgumentMatchers.any());

        assertThatThrownBy(() -> process(
            "{\"status\":\"failed\",\"error\":\"provider rejected\"}", task))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("provider rejected");
    }

    @Test
    void exposesOnlyTheNeutralModelTaskPort() {
        assertThat(handler).isInstanceOf(AssistantModelTaskPort.class);
        assertThatThrownBy(() -> handler.pull(" ", UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("authorization snapshot");
    }

    @Test
    void authorizedPullUsesDurableTaskSubmissionBoundary() {
        TaskLifecycleService authorizedLifecycle = mock(TaskLifecycleService.class);
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        AssistantModelTaskService authorizedHandler = new AssistantModelTaskService(
                mock(OllamaManagementService.class),
                new ObjectMapper(),
                authorizedLifecycle,
                taskEvents,
                authorization
        );
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        BackgroundAuthorizationSnapshot snapshot = new BackgroundAuthorizationSnapshot(
                UUID.randomUUID(),
                "stamp",
                IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                AuthorizationResourceScope.instance("model:qwen"),
                Instant.parse("2026-07-16T00:00:00Z")
        );
        when(authorizedLifecycle.submitAuthorizedTask(eq(sessionId), eq(snapshot), any()))
                .thenReturn(Mono.just(taskId));

        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(
                        authorizedHandler.pull("qwen", sessionId, snapshot)))
                .assertNext(submission -> assertThat(submission.taskId()).isEqualTo(taskId))
                .verifyComplete();

        verify(authorizedLifecycle).submitAuthorizedTask(eq(sessionId), eq(snapshot), any());
    }

    private String translate(String value) {
        return (String) invoke("translateStatus", new Class<?>[]{String.class}, value);
    }

    private String format(long value) {
        return (String) invoke("formatBytesPerSecond", new Class<?>[]{long.class}, value);
    }

    private long speed(UUID taskId, Object progress) {
        return (long) invoke("calculateDownloadSpeed",
            new Class<?>[]{UUID.class, progress.getClass()}, taskId, progress);
    }

    private void process(String json, UUID taskId) {
        invoke("processProgressChunk",
            new Class<?>[]{String.class, UUID.class, String.class}, json, taskId, "model");
    }

    private Object progress(String digest, Long completed) {
        try {
            Class<?> type = java.util.Arrays.stream(AssistantModelTaskService.class.getDeclaredClasses())
                .filter(candidate -> candidate.getSimpleName().equals("OllamaProgressResponse"))
                .findFirst().orElseThrow();
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance("pulling", digest, 10_000L, completed, null);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AssistantModelTaskService.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(handler, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
