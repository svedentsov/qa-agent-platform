package com.example.ragollama.agent.datageneration.domain;

import com.example.ragollama.agent.datageneration.model.DataProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class DifferentialPrivacyService {

    public DataProfile privatize(DataProfile profile, double epsilon) {
        log.info("Применение дифференциальной приватности к профилю с epsilon={}", epsilon);

        Map<String, DataProfile.ColumnProfile> privateColumnProfiles = new HashMap<>();
        profile.getColumnProfiles().forEach((name, colProfile) -> {
            Map<String, Long> noisyCounts = new HashMap<>();
            if (colProfile.getValueCounts() != null) {
                colProfile.getValueCounts().forEach((value, count) -> {
                    long noise = (long) (Math.random() * (1 / epsilon) * 2 - (1 / epsilon));
                    noisyCounts.put(value, Math.max(0, count + noise));
                });
            }

            DataProfile.ColumnProfile privateColProfile = DataProfile.ColumnProfile.builder()
                    .dataType(colProfile.getDataType())
                    .valueCounts(noisyCounts)
                    .nullCount(Math.max(0, colProfile.getNullCount() + (long) (Math.random() * 2 - 1)))
                    .mean(colProfile.getMean() != null ? colProfile.getMean() + (Math.random() * 0.1 - 0.05) : null)
                    .build();
            privateColumnProfiles.put(name, privateColProfile);
        });

        return DataProfile.builder()
                .rowCount(profile.getRowCount())
                .columnProfiles(privateColumnProfiles)
                .build();
    }
}
