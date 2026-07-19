package com.svedentsov.qa.orchestration.architecture;

import com.svedentsov.qa.orchestration.support.EffectiveGradlePolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationCiFilterContractTest {

    private static final Pattern EXACT_TEST_FILTER = Pattern.compile(
            "includeTestsMatching\\s+'([^']+)'"
    );

    @Test
    void everyExactCiTestFilterPointsToAnExistingTestClass() throws Exception {
        String build = EffectiveGradlePolicy.load().source();
        Matcher matcher = EXACT_TEST_FILTER.matcher(build);
        List<String> missing = new ArrayList<>();

        while (matcher.find()) {
            String className = matcher.group(1);
            if (className.indexOf('*') >= 0) {
                continue;
            }
            Path source = Path.of("src/test/java", className.replace('.', '/') + ".java");
            if (!Files.isRegularFile(source)) {
                missing.add(className);
            }
        }

        assertThat(missing)
                .as("exact Gradle test filters must not silently point to deleted tests")
                .isEmpty();
    }
}
