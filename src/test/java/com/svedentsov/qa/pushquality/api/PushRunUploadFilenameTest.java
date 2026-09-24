package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationRescoreService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushUploadSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.web.util.UriUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushRunUploadFilenameTest {
    private final UUID projectId = UUID.randomUUID();
    private final PushEvaluationUploadService uploads = mock(PushEvaluationUploadService.class);
    private final PushEvaluationStartService starts = mock(PushEvaluationStartService.class);
    private final PushEvaluationRescoreService rescores = mock(PushEvaluationRescoreService.class);
    private final PushEvaluationLifecycleService lifecycle = mock(PushEvaluationLifecycleService.class);
    private final PushRunController controller = new PushRunController(
        uploads, starts, rescores, lifecycle, mock(PushAuditTransportVersionService.class)
    );

    static Stream<String> filenames() {
        return Stream.of("pushes.csv", "Пуши для Игоря.xlsx", "Тест + 50% %2F.csv",
            "数据 🚀.xlsx", "a".repeat(251) + ".csv");
    }

    @ParameterizedTest(name = "valid filename case {index}")
    @MethodSource("filenames")
    void decodesFilenameOnceWithoutStartingEvaluation(String filename) {
        when(uploads.upload(eq(projectId), any())).thenReturn(Mono.empty());
        StepVerifier.create(controller.upload(projectId,
            UriUtils.encode(filename, StandardCharsets.UTF_8),
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(new byte[] {1}))))
            .verifyComplete();

        ArgumentCaptor<PushUploadSource> source = ArgumentCaptor.forClass(PushUploadSource.class);
        verify(uploads).upload(eq(projectId), source.capture());
        assertThat(source.getValue().filename()).isEqualTo(filename);
        verifyNoInteractions(lifecycle);
    }

    static Stream<String> invalidHeaders() {
        return Stream.of("", "%", "%GG.csv", "%C3%28.csv", "%FF.csv",
            "..%2Fpushes.csv", "..%5Cpushes.csv", "push%00.csv", "push%0D%0A.csv",
            "push%09.csv", "push.csv%0A", "%09push.csv", "Пуши.csv", "push.exe", "a".repeat(252) + ".csv",
            "%20".repeat(1021));
    }

    @ParameterizedTest(name = "invalid filename case {index}")
    @MethodSource("invalidHeaders")
    void rejectsMalformedEncodingAndUnsafeDecodedNames(String header) {
        assertThatThrownBy(() -> controller.upload(projectId, header, Flux.empty()))
            .isInstanceOfSatisfying(PushQualityFailure.class, failure -> {
                assertThat(failure.kind()).isEqualTo(PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY);
                assertThat(failure.code()).isEqualTo("CSV_FILE_REQUIRED");
            });
        verifyNoInteractions(uploads, starts, rescores, lifecycle);
    }
}
