package com.svedentsov.qa.pushquality.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("app.pushquality.profile-calibration-worker")
public record PushProfileCalibrationWorkerProperties(
        boolean enabled,
        Duration leaseDuration
) {

    public PushProfileCalibrationWorkerProperties {
        leaseDuration = leaseDuration == null
                ? Duration.ofMinutes(2)
                : leaseDuration;
        if (leaseDuration.compareTo(Duration.ofSeconds(15)) < 0
                || leaseDuration.compareTo(Duration.ofMinutes(10)) > 0) {
            throw new IllegalArgumentException(
                    "invalid Push profile calibration worker configuration"
            );
        }
    }
}
