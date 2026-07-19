package com.svedentsov.qa.orchestration;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationPublicErrorBoundaryTest {

    private static final Pattern RAW_RESPONSE_EXCEPTION = Pattern.compile(
            "new\\s+ResponseStatusException\\s*\\([^;]{0,1200}?\\.getMessage\\s*\\(",
            Pattern.DOTALL
    );
    private static final Pattern SERVER_LOG_CALL = Pattern.compile(
            "\\blog\\s*\\.\\s*(?:trace|debug|info|warn|error)\\s*\\(.*?\\)\\s*;",
            Pattern.DOTALL
    );
    private static final Pattern RAW_THROWABLE_PROJECTION = Pattern.compile(
            "(?i)\\b(?:error|failure|throwable|cause|[a-z_$][\\w$]*(?:error|failure|throwable|cause))"
                    + "\\s*\\.\\s*"
                    + "(?:getMessage|getLocalizedMessage|getClass|getStackTrace|toString)\\s*\\("
    );
    private static final Pattern RAW_THROWABLE_STRINGIFICATION = Pattern.compile(
            "(?i)(?:String\\.valueOf|Objects\\.toString)\\s*\\(\\s*"
                    + "(?:error|failure|throwable|cause|[a-z_$][\\w$]*(?:error|failure|throwable|cause))\\b"
    );
    private static final Pattern RAW_THROWABLE_LOG_ARGUMENT = Pattern.compile(
            "(?is),\\s*(?:e|ex|error|failure|throwable|cause)\\s*\\)\\s*;$"
    );
    private static final Map<String, String> DURABLE_OR_PUBLIC_ERROR_PATHS = Map.ofEntries(
            Map.entry("runtime/delegation/DurableDelegationReentryWorker.java", "retryReentry"),
            Map.entry("runtime/delegation/AgentDurableDelegationExecutionCoordinator.java", "escalate/observation"),
            Map.entry("runtime/loop/AgentRuntimeExecutionStep.java", "execution observation"),
            Map.entry("runtime/postrun/PostRunReviewRunner.java", "durable/public review failure"),
            Map.entry("runtime/postrun/PostRunEvaluationHarness.java", "evaluation result"),
            Map.entry("runtime/schedule/ScheduledAgentRuntimeJobHandler.java", "scheduled result"),
            Map.entry("runtime/source/ingestion/worker/SourceIngestionWorker.java", "source retry result"),
            Map.entry("runtime/workspace/AgentTaskWorkspaceGitService.java", "durable workspace facts"),
            Map.entry("runtime/workspace/execution/WorkspaceCompletionRecoveryDispatcher.java", "completion retry"),
            Map.entry("runtime/workspace/journey/requirement/PublishRequirementChangeSetUseCase.java", "publication retry")
    );

    @Test
    void productionStreamErrorsCanOnlyBeConstructedByTheStableFactory() throws Exception {
        Path sourceRoot = Path.of("src/main/java");
        List<String> violations = new ArrayList<>();
        try (var paths = Files.walk(sourceRoot)) {
            for (Path path : paths.filter(candidate -> candidate.toString().endsWith(".java")).toList()) {
                String source = Files.readString(path);
                if (source.contains("new UniversalResponse.Error(")
                        && !path.endsWith("OrchestrationErrorFactory.java")) {
                    violations.add(path.toString());
                }
            }
        }
        assertThat(violations)
                .as("public stream errors must have stable code/retryability/diagnostic reference and no raw throwable text")
                .isEmpty();
    }

    @Test
    void dangerousRawThrowableConcatenationIsAbsentFromPublicOrchestrationBoundaries() throws Exception {
        String sources;
        try (var paths = Files.walk(Path.of("src/main/java/com/svedentsov/qa/orchestration"))) {
            StringBuilder joined = new StringBuilder();
            for (Path path : paths.filter(candidate -> candidate.toString().endsWith(".java")).toList()) {
                if (path.endsWith("OrchestrationPublicErrorBoundaryTest.java")) continue;
                joined.append(Files.readString(path)).append('\n');
            }
            sources = joined.toString();
        }
        assertThat(sources)
                .doesNotContain("new UniversalResponse.Error(\"Ошибка потока: \" +")
                .doesNotContain("new UniversalResponse.Error(\"Внутренняя ошибка: \" +")
                .doesNotContain("new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage()")
                .doesNotContain("setFailureMessage(redact(error.getMessage()))");
    }

    @Test
    void responseStatusExceptionsCannotExposeThrowableMessages() throws Exception {
        List<String> violations = new ArrayList<>();
        try (var paths = Files.walk(Path.of("src/main/java/com/svedentsov/qa/orchestration"))) {
            for (Path path : paths.filter(candidate -> candidate.toString().endsWith(".java")).toList()) {
                if (RAW_RESPONSE_EXCEPTION.matcher(Files.readString(path)).find()) {
                    violations.add(path.toString());
                }
            }
        }
        assertThat(violations)
                .as("HTTP error reasons must use stable safe text, never Throwable.getMessage()")
                .isEmpty();
    }

    @Test
    void serverLogsCannotCopyRawThrowableTextOrThrowableObjects() throws Exception {
        List<String> violations = new ArrayList<>();
        try (var paths = Files.walk(Path.of("src/main/java/com/svedentsov/qa/orchestration"))) {
            for (Path path : paths.filter(candidate -> candidate.toString().endsWith(".java")).toList()) {
                String source = Files.readString(path);
                var calls = SERVER_LOG_CALL.matcher(source);
                while (calls.find()) {
                    String call = calls.group();
                    if (call.contains(".getMessage(")
                            || call.contains(".getLocalizedMessage(")
                            || call.contains(".getStackTrace(")
                            || RAW_THROWABLE_LOG_ARGUMENT.matcher(call).find()) {
                        violations.add(path + ": " + call.replaceAll("\\s+", " ").trim());
                    }
                }
            }
        }
        assertThat(violations)
                .as("server logs must use AgentRuntimeLogSanitizer instead of raw throwable data")
                .isEmpty();
    }

    @Test
    void durableReasonsAndPublicObservationsUseOnlyStableErrorCategories() throws Exception {
        Path orchestrationRoot = Path.of("src/main/java/com/svedentsov/qa/orchestration");
        List<String> violations = new ArrayList<>();

        for (Map.Entry<String, String> criticalPath : DURABLE_OR_PUBLIC_ERROR_PATHS.entrySet()) {
            Path path = orchestrationRoot.resolve(criticalPath.getKey());
            String source = Files.readString(path);
            String persistenceAndPublicCode = SERVER_LOG_CALL.matcher(source).replaceAll("");
            if (RAW_THROWABLE_PROJECTION.matcher(persistenceAndPublicCode).find()
                    || RAW_THROWABLE_STRINGIFICATION.matcher(persistenceAndPublicCode).find()) {
                violations.add(criticalPath.getKey() + " [" + criticalPath.getValue() + "]");
            }
            assertThat(persistenceAndPublicCode)
                    .as("critical failure path must invoke the shared stable classifier: " + criticalPath.getKey())
                    .contains("ImprovementContractValues.safeErrorSummary(");
        }

        assertThat(violations)
                .as("durable reasons and public observations must not persist throwable text or class names; "
                        + "server-only log calls remain allowed")
                .isEmpty();
    }
}
