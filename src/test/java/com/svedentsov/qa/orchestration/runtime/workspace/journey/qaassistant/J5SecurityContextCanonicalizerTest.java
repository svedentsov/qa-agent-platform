package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.StoredSource;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J5SecurityContextCanonicalizerTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final J5SecurityContextCanonicalizer canonicalizer =
            new J5SecurityContextCanonicalizer(mapper);

    @Test
    void derivesAndBindsAllHashesInsteadOfTrustingTheClient() throws Exception {
        var request = J5SecurityContextApiDtos.create(
                mapper.readTree(J5SecurityContextApiDtosTest.inlineJson()));
        Instant observedAt = Instant.parse("2026-07-13T10:00:00Z");

        var first = canonicalizer.inline(request.inlineInput(), observedAt);
        var second = canonicalizer.inline(request.inlineInput(), observedAt);

        assertThat(first).isEqualTo(second);
        var open = mapper.readTree(first.openApiPayload());
        var code = mapper.readTree(first.codePayload());
        var policy = mapper.readTree(first.accessPolicyPayload());
        assertThat(open.path("documentHash").asText()).matches("[0-9a-f]{64}");
        assertThat(code.path("treeHash").asText()).matches("[0-9a-f]{64}");
        assertThat(policy.path("openApiDocumentHash").asText())
                .isEqualTo(open.path("documentHash").asText());
        assertThat(policy.path("codeTreeHash").asText())
                .isEqualTo(code.path("treeHash").asText());
        assertThat(policy.path("rules").get(0).path("evidenceContentHash").asText())
                .isEqualTo(code.path("treeHash").asText());
    }

    @Test
    void recanonicalizesAStoredVerifiedSourceAndRejectsDerivedHashTampering() throws Exception {
        var request = J5SecurityContextApiDtos.create(
                mapper.readTree(J5SecurityContextApiDtosTest.inlineJson()));
        var prepared = canonicalizer.inline(
                request.inlineInput(), Instant.parse("2026-07-13T10:00:00Z"));
        StoredSource source = new StoredSource(
                UUID.randomUUID(), prepared.sourceLabel(), prepared.openApiPayload(),
                prepared.codePayload(), prepared.accessPolicyPayload(), prepared.observedAt());

        assertThat(canonicalizer.stored(source)).isEqualTo(prepared);

        String actual = mapper.readTree(prepared.openApiPayload())
                .path("documentHash").asText();
        String different = (actual.charAt(0) == 'a' ? "b" : "a") + actual.substring(1);
        StoredSource tampered = new StoredSource(
                source.sourceId(), source.sourceLabel(),
                prepared.openApiPayload().replace(actual, different),
                prepared.codePayload(), prepared.accessPolicyPayload(), prepared.observedAt());
        assertThatThrownBy(() -> canonicalizer.stored(tampered))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J5_STORED_SOURCE_DERIVED_HASH_INVALID");
    }
}
