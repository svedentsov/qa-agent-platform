package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J3RunContextApiDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsOnlyTheExactRunReferenceAndReplayKey() throws Exception {
        var request = J3RunContextApiDtos.create(mapper.readTree("""
                {"runRef":" 123e4567-e89b-12d3-a456-426614174000 ",
                 "idempotencyKey":" j3-capture-1 "}
                """));

        assertThat(request.runRef()).isEqualTo("123e4567-e89b-12d3-a456-426614174000");
        assertThat(request.idempotencyKey()).isEqualTo("j3-capture-1");

        assertThatThrownBy(() -> J3RunContextApiDtos.create(mapper.readTree("""
                {"runRef":"123e4567-e89b-12d3-a456-426614174000",
                 "idempotencyKey":"j3-capture-1","workspaceId":"foreign"}
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SHAPE_INVALID");
        assertThatThrownBy(() -> J3RunContextApiDtos.create(mapper.readTree("""
                {"runRef":"../other-run","idempotencyKey":"j3-capture-1"}
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("FIELD_INVALID:runRef");
    }
}
