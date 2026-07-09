package com.svedentsov.qa.orchestration.doctor;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Описывает вложенный компонент Agent Doctor Properties, используемый в контуре диагностики Agent Doctor.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.agent-doctor")
public class AgentDoctorProperties {

    private boolean enabled = true;
    private boolean scheduledScansEnabled = false;
    private boolean repairProposalsEnabled = true;
    private boolean autoVerifyEnabled = false;
    private int defaultLookbackHours = 24;
    private int maxTrajectoriesPerScan = 100;
    private int loopSignalThreshold = 4;
    private int tokenBloatEventThreshold = 30;
}
