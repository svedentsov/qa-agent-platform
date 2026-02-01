package com.example.ragollama.optimization;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.optimization.index")
public class IndexOptimizerProperties {

    private boolean enabled = false;

    private String cron = "0 0 4 * * ?";

    private StaleDocumentDetection staleDocumentDetection = new StaleDocumentDetection();

    @Getter
    @Setter
    public static class StaleDocumentDetection {
        private boolean enabled = true;
    }
}
