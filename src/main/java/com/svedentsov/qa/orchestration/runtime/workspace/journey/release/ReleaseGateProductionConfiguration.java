package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Complete production composition of the neutral J7 service. */
@Configuration(proxyBeanMethods = false)
public class ReleaseGateProductionConfiguration {

    @Bean
    ReleaseHashing releaseHashing(ObjectMapper objectMapper) {
        return new ReleaseHashing(objectMapper);
    }

    @Bean
    ReleaseEvidencePort j1ReleaseEvidencePort(ReleaseEvidenceSelectionRegistry registry) {
        return selected(registry, JourneySource.J1_REQUIREMENTS);
    }

    @Bean
    ReleaseEvidencePort j2ReleaseEvidencePort(ReleaseEvidenceSelectionRegistry registry) {
        return selected(registry, JourneySource.J2_REGRESSION);
    }

    @Bean
    ReleaseEvidencePort j3ReleaseEvidencePort(ReleaseEvidenceSelectionRegistry registry) {
        return selected(registry, JourneySource.J3_DEFECT_RETEST);
    }

    @Bean
    ReleaseEvidencePort j4ReleaseEvidencePort(ReleaseEvidenceSelectionRegistry registry) {
        return selected(registry, JourneySource.J4_EXPLORATORY_UI);
    }

    @Bean
    ReleaseEvidencePort j5ReleaseEvidencePort(ReleaseEvidenceSelectionRegistry registry) {
        return selected(registry, JourneySource.J5_SECURITY);
    }

    @Bean
    ReleaseEvidencePort j6ReleaseEvidencePort(ReleaseEvidenceSelectionRegistry registry) {
        return selected(registry, JourneySource.J6_TEST_DATA);
    }

    @Bean
    ReleaseGateService releaseGateService(
        List<ReleaseEvidencePort> evidencePorts,
        ReleaseGateApprovalCoordinator approvals,
        ReleaseGateRepository repository,
        ReleaseHashing hashing
    ) {
        return new ReleaseGateService(
            evidencePorts, approvals, approvals, repository, hashing);
    }

    private ReleaseEvidencePort selected(
        ReleaseEvidenceSelectionRegistry registry,
        JourneySource source
    ) {
        return new SelectedReleaseEvidencePort(registry, source);
    }

    private record SelectedReleaseEvidencePort(
        ReleaseEvidenceSelectionRegistry registry,
        JourneySource source
    ) implements ReleaseEvidencePort {
        private SelectedReleaseEvidencePort {
            Objects.requireNonNull(registry, "registry");
            Objects.requireNonNull(source, "source");
        }

        @Override
        public Mono<EvidenceReadResult> read(EvidenceQuery query) {
            return registry.read(source, query);
        }
    }
}
