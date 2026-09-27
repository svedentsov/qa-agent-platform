package com.svedentsov.qa.shared.processing;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;

class PiiRedactionPolicySnapshotTest {
    @Test void snapshotUsesEffectiveCompiledRulesAndSurvivesSubsequentConfigurationChanges() {
        var properties=new PiiRedactionService.PiiRedactionProperties();
        properties.setEnabled(true); properties.setPatterns(List.of("private"));
        var service=new PiiRedactionService(properties);
        assertThat(service.snapshot()).isEmpty();
        ReflectionTestUtils.invokeMethod(service,"init");
        var first=service.snapshot().orElseThrow();
        properties.setPatterns(List.of("other"));
        assertThat(service.snapshot().orElseThrow().fingerprint()).isEqualTo(first.fingerprint());
        ReflectionTestUtils.invokeMethod(service,"init");
        var second=service.snapshot().orElseThrow();
        assertThat(second.fingerprint()).isNotEqualTo(first.fingerprint());
        assertThat(first.redact("private other")).isEqualTo("[REDACTED] other");
        assertThat(second.redact("private other")).isEqualTo("private [REDACTED]");
        properties.setEnabled(false);
        assertThat(service.snapshot()).isEmpty();
        assertThat(first.redact("private")).isEqualTo("[REDACTED]");
        assertThat(first.toString()).isEqualTo("PiiRedactionPolicySnapshot[REDACTED]");
    }
    @Test void ruleOrderingAndRegexFlagsArePartOfThePolicyIdentity() {
        var properties=new PiiRedactionService.PiiRedactionProperties(); properties.setEnabled(true);
        var service=new PiiRedactionService(properties);
        var fingerprints=new java.util.HashSet<String>();
        for(var patterns:List.of(List.of("first","second"),List.of("second","first"),List.of("(?i)first","second"))) {
            properties.setPatterns(patterns); ReflectionTestUtils.invokeMethod(service,"init");
            fingerprints.add(service.snapshot().orElseThrow().fingerprint());
        }
        assertThat(fingerprints).hasSize(3);
    }
}
