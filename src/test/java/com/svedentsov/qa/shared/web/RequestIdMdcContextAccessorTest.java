package com.svedentsov.qa.shared.web;

import io.micrometer.context.ContextRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdMdcContextAccessorTest {

    private final RequestIdMdcContextAccessor accessor = new RequestIdMdcContextAccessor();

    @AfterEach
    void cleanUp() {
        accessor.unregister();
        MDC.clear();
    }

    @Test
    void registersAuthoritativeReactorKeyAndManagesOnlyRequestIdMdcEntry() {
        MDC.put("unrelated", "preserved");
        accessor.register();

        assertThat(ContextRegistry.getInstance().getThreadLocalAccessors())
                .anySatisfy(registered -> assertThat(registered.key())
                        .isEqualTo(RequestIdFilter.REACTOR_CONTEXT_KEY));

        accessor.setValue("req-417");
        assertThat(accessor.getValue()).isEqualTo("req-417");
        assertThat(MDC.get("unrelated")).isEqualTo("preserved");

        accessor.setValue();
        assertThat(accessor.getValue()).isNull();
        assertThat(MDC.get("unrelated")).isEqualTo("preserved");
    }
}
