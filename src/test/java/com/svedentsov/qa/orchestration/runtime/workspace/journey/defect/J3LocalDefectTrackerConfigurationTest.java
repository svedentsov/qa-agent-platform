package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class J3LocalDefectTrackerConfigurationTest {

    @Test
    void localTrackerIsDefaultFallbackAndRequiresProtectedArtifactReader() {
        Method method = Arrays.stream(J3LocalDefectTrackerConfiguration.class
                        .getDeclaredMethods())
                .filter(candidate -> candidate.getName()
                        .equals("platformIssueDefectTrackerGateway"))
                .findFirst().orElseThrow();
        ConditionalOnProperty property = method.getAnnotation(ConditionalOnProperty.class);
        ConditionalOnBean beans = method.getAnnotation(ConditionalOnBean.class);

        assertThat(property).isNotNull();
        assertThat(property.prefix())
                .isEqualTo("app.agent-workflow.defect-journey.local-tracker");
        assertThat(property.name()).containsExactly("enabled");
        assertThat(property.havingValue()).isEqualTo("true");
        assertThat(property.matchIfMissing()).isTrue();
        assertThat(beans).isNotNull();
        assertThat(beans.value()).containsExactly(DefectProtectedArtifactContentPort.class);
    }
}
