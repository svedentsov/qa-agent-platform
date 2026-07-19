package com.svedentsov.qa.web.infrastructure.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FileManagerPropertiesTest {

    @Test
    void convertsConfiguredMebibytesToExactStreamingByteLimit() {
        FileManagerProperties properties = new FileManagerProperties();
        properties.setMaxFileSizeMb(10);

        assertThat(properties.getMaxFileSizeBytes()).isEqualTo(10L * 1024L * 1024L);
    }
}
