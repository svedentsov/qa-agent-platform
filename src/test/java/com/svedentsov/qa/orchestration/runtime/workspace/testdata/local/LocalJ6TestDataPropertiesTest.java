package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalJ6TestDataPropertiesTest {

    @Test
    void stillRequiresExplicitEnablement() {
        assertThatThrownBy(() -> new LocalJ6TestDataProperties(false, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_LOCAL_CONFIGURATION_MUST_BE_EXPLICITLY_ENABLED");
    }

    @Test
    void worksWithoutAnyKeyAndRetainsLimits() {
        LocalJ6TestDataProperties properties =
                new LocalJ6TestDataProperties(true, null, null, null, null, null);
        assertThat(LocalJ6TestDataProperties.class.getRecordComponents())
                .noneMatch(field -> field.getName().toLowerCase().contains("encrypt"));
        assertThat(properties.maximumRows()).isEqualTo(10_000);
        assertThat(properties.maximumRetention()).isEqualTo(Duration.ofDays(7));
    }

}
