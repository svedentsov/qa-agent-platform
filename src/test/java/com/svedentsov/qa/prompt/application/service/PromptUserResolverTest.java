package com.svedentsov.qa.prompt.application.service;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;

class PromptUserResolverTest {

    @Test
    void shouldUseIdentityFromRequestContext() {
        PromptUserResolver resolver = new PromptUserResolver(new SecurityContextAccessor(""), "anonymous_user");
        RequestIdentity identity = new RequestIdentity("qa.lead@example.test", "u-42", List.of(), List.of());

        StepVerifier.create(resolver.resolve()
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectNext("qa.lead@example.test")
                .verifyComplete();
    }

    @Test
    void shouldUsePromptAnonymousUserWhenIdentityIsMissing() {
        PromptUserResolver resolver = new PromptUserResolver(new SecurityContextAccessor(""), "prompt-anonymous");

        StepVerifier.create(resolver.resolve())
                .expectNext("prompt-anonymous")
                .verifyComplete();
    }
}
