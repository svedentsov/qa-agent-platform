package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryBrowserPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryBrowserReceiptVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHumanReviewVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryJourneyRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryJourneyService;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.r2dbc.core.DatabaseClient;

/** Локальная/тестовая сборка J4 существует только после явного включения свойства. */
@Configuration(proxyBeanMethods = false)
@Profile({"local", "test"})
@ConditionalOnProperty(
        name = "qa.orchestration.j4.local-browser.enabled",
        havingValue = "true"
)
@EnableConfigurationProperties({
        LocalExploratoryBrowserProperties.class,
        J4DeploymentProofProperties.class
})
public class LocalExploratoryBrowserConfiguration {

    @Bean
    LoopbackTestAddressPolicy j4LoopbackTestAddressPolicy() {
        return new LoopbackTestAddressPolicy();
    }

    @Bean
    LocalBrowserReceiptCodec j4LocalBrowserReceiptCodec(ObjectMapper mapper) {
        return new LocalBrowserReceiptCodec(mapper);
    }

    @Bean
    ExploratoryHashing j4ExploratoryHashing(ObjectMapper mapper) {
        return new ExploratoryHashing(mapper);
    }

    @Bean
    J4DeploymentArtifactFingerprint j4DeploymentArtifactFingerprint() {
        ClasspathJ4DeploymentArtifactFingerprint fingerprint =
                ClasspathJ4DeploymentArtifactFingerprint.from(
                LocalExploratoryBrowserConfiguration.class,
                LocalExploratoryBrowserConfiguration.class.getClassLoader());
        return fingerprint;
    }

    @Bean
    J4DeploymentProofGate j4DeploymentProofGate(
            J4DeploymentProofProperties properties,
            LocalExploratoryBrowserProperties browser,
            J4DeploymentArtifactFingerprint artifactFingerprint
    ) {
        return new J4DeploymentProofGate(properties, browser, artifactFingerprint);
    }

    @Bean
    @ConditionalOnBean(DatabaseClient.class)
    ExploratoryBrowserReceiptLedger j4ExploratoryBrowserReceiptLedger(DatabaseClient database) {
        return new PostgresExploratoryBrowserReceiptLedger(database);
    }

    @Bean
    SanitizedExploratoryArtifactStore j4SanitizedExploratoryArtifactStore(
            LocalExploratoryBrowserProperties properties,
            ObjectMapper mapper
    ) {
        return new SanitizedExploratoryArtifactStore(properties, mapper);
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnBean(ExploratoryBrowserReceiptLedger.class)
    @ConditionalOnMissingBean(ExploratoryBrowserPort.class)
    ExploratoryBrowserPort j4LocalIsolatedPlaywrightBrowser(
            LocalExploratoryBrowserProperties properties,
            LoopbackTestAddressPolicy addressPolicy,
            SanitizedExploratoryArtifactStore artifacts,
            ExploratoryBrowserReceiptLedger ledger,
            LocalBrowserReceiptCodec codec,
             ExploratoryHashing hashing,
             ObjectMapper mapper,
             OrchestrationTimeSource timeSource,
             BackgroundTaskSupervisor backgroundSupervisor
     ) {
         return new LocalIsolatedPlaywrightBrowserAdapter(
                 properties, addressPolicy, artifacts, ledger, codec, hashing, mapper, timeSource,
                 backgroundSupervisor);
     }

    @Bean
    @ConditionalOnBean({ExploratoryBrowserReceiptLedger.class, ExploratoryBrowserPort.class})
    @ConditionalOnMissingBean(ExploratoryBrowserReceiptVerifier.class)
    ExploratoryBrowserReceiptVerifier j4SourceBackedBrowserReceiptVerifier(
            ExploratoryBrowserReceiptLedger ledger,
            LocalBrowserReceiptCodec codec,
            SanitizedExploratoryArtifactStore artifacts,
            ExploratoryHashing hashing,
            OrchestrationTimeSource timeSource
    ) {
        return new SourceBackedExploratoryBrowserReceiptVerifier(
                ledger, codec, artifacts, hashing, timeSource);
    }

    @Bean
    @ConditionalOnBean({ExploratoryBrowserPort.class, ExploratoryBrowserReceiptVerifier.class,
            ExploratoryJourneyRepository.class})
    @ConditionalOnMissingBean(ExploratoryJourneyService.class)
    ExploratoryJourneyService j4ExploratoryJourneyService(
            ExploratoryBrowserPort browser,
            ExploratoryBrowserReceiptVerifier verifier,
            ExploratoryJourneyRepository repository,
            ExploratoryHashing hashing,
            ObjectProvider<ExploratoryHumanReviewVerifier> humanReviewVerifier
    ) {
        ExploratoryHumanReviewVerifier human = humanReviewVerifier.getIfAvailable();
        return human == null
                ? new ExploratoryJourneyService(browser, verifier, repository, hashing)
                : new ExploratoryJourneyService(browser, verifier, human, repository, hashing);
    }
}
