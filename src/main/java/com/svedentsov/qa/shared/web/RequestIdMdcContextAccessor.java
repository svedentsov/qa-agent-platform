package com.svedentsov.qa.shared.web;

import io.micrometer.context.ContextRegistry;
import io.micrometer.context.ThreadLocalAccessor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/** Bridges the authoritative Reactor request id into MDC across thread hops. */
@Component
public class RequestIdMdcContextAccessor implements ThreadLocalAccessor<String> {

    public static final String MDC_KEY = "requestId";

    @PostConstruct
    void register() {
        ContextRegistry.getInstance().removeThreadLocalAccessor(key());
        ContextRegistry.getInstance().registerThreadLocalAccessor(this);
    }

    @PreDestroy
    void unregister() {
        ContextRegistry.getInstance().removeThreadLocalAccessor(key());
        MDC.remove(MDC_KEY);
    }

    @Override
    public Object key() {
        return RequestIdFilter.REACTOR_CONTEXT_KEY;
    }

    @Override
    public String getValue() {
        return MDC.get(MDC_KEY);
    }

    @Override
    public void setValue(String value) {
        if (value == null) {
            MDC.remove(MDC_KEY);
        } else {
            MDC.put(MDC_KEY, value);
        }
    }

    @Override
    public void setValue() {
        MDC.remove(MDC_KEY);
    }
}
