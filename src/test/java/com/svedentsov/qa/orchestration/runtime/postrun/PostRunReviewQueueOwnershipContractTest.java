package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunReviewQueueOwnershipContractTest {

    @Test
    void dispatcherOnlyQueuesAndCannotTerminalizeReview() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/postrun/PostRunReviewDispatcher.java"
        ));

        assertThat(source).contains("reviewService.queue(request)");
        assertThat(source).doesNotContain(
                "reviewService.complete(",
                "reviewService.fail(",
                "reviewService.skip(",
                "reviewService.attachEvidence(",
                "runner.run("
        );
    }

    @Test
    void onlyTheDurableClaimMethodIsAnExecutionBoundary() {
        Set<String> internalServiceMethods = Set.of(
                "markRunning", "attachEvidence", "complete", "skip", "fail"
        );
        Arrays.stream(PostRunReviewService.class.getDeclaredMethods())
                .filter(method -> internalServiceMethods.contains(method.getName()))
                .forEach(method -> assertThat(Modifier.isPublic(method.getModifiers()))
                        .as(method.toGenericString())
                        .isFalse());

        assertThat(Arrays.stream(PostRunReviewRunner.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("run")))
                .isEmpty();
        assertThat(Arrays.stream(PostRunReviewRunner.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("runClaim")))
                .hasSize(1);
    }
}
