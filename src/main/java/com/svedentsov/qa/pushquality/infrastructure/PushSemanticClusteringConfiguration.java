package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticDuplicateAnalyzer;
import com.svedentsov.qa.pushquality.application.PushSemanticNeighbourPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class PushSemanticClusteringConfiguration {

    @Bean
    PushSemanticDuplicateAnalyzer pushSemanticDuplicateAnalyzer(
            PushSemanticNeighbourPort neighbours
    ) {
        return new PushSemanticDuplicateAnalyzer(neighbours);
    }
}
