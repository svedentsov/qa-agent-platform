package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class PushGoldenNativeFailureDiagnosticTest {
    @Test void persistsOnlyCodeAndTechnicalLocationWithoutExceptionMessages() {
        String privateMessage=java.util.UUID.randomUUID().toString();
        var cause=new IllegalArgumentException(privateMessage);
        cause.setStackTrace(new StackTraceElement[]{new StackTraceElement(
            "com.svedentsov.qa.pushquality.domain.Content","normalize","Content.java",42)});
        var error=new RuntimeException(privateMessage,cause);
        error.setStackTrace(new StackTraceElement[0]);
        var diagnostic=PushGoldenNativeWorkerProcessor.diagnose(error);
        assertThat(diagnostic.code()).isEqualTo("GOLDEN_NATIVE_ILLEGAL_ARGUMENT_EXCEPTION");
        assertThat(diagnostic.origin()).endsWith("Content.normalize:42");
        assertThat(diagnostic.toString().contains(privateMessage)).isFalse();
        assertThat(PushGoldenNativeWorkerProcessor.diagnose(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,
            "GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN",cause)).code()).isEqualTo("GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN");
    }
}
