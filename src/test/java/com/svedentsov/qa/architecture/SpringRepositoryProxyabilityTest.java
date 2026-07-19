package com.svedentsov.qa.architecture;

import com.svedentsov.qa.orchestration.retirement.LegacyRuntimeProbeCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Modifier;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpringRepositoryProxyabilityTest {

    @Test
    void everyObservedLegacySpringTargetHasAnApplicableProxyStrategy() {
        List<String> violations = LegacyRuntimeProbeCatalog.current().bindings().stream()
                .filter(binding -> binding.mechanism() == LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP)
                .map(this::finalTargetWithoutInterfaceProxy)
                .filter(value -> value != null)
                .toList();

        assertThat(violations)
                .as("non-final targets use the ordinary advisor; final targets require the explicit interface proxy")
                .isEmpty();
    }

    private String finalTargetWithoutInterfaceProxy(LegacyRuntimeProbeCatalog.ProbeBinding binding) {
        try {
            Class<?> target = Class.forName(binding.targetTypeName());
            if (!Modifier.isFinal(target.getModifiers())) {
                return null;
            }
            return ClassUtils.getAllInterfacesForClass(target).length == 0
                    ? binding.targetTypeName()
                    : null;
        } catch (ClassNotFoundException error) {
            return binding.targetTypeName() + " cannot be loaded";
        }
    }
}
