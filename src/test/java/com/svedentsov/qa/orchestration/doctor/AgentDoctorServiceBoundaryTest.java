package com.svedentsov.qa.orchestration.doctor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AgentDoctorServiceBoundaryTest {
    private AgentDoctorService service;

    @BeforeEach
    void setUp() {
        AgentDoctorProperties properties = new AgentDoctorProperties();
        properties.setEnabled(true);
        properties.setRepairProposalsEnabled(true);
        service = new AgentDoctorService(
            mock(AgentHealthScanRepository.class),
            mock(AgentHealthSignalRepository.class),
            mock(AgentDiagnosisRepository.class),
            mock(AgentRepairProposalRepository.class),
            mock(AgentDoctorAuditEventRepository.class),
            mock(CompletedRunEvidenceQueryPort.class),
            properties,
            new ObjectMapper(),
            mock(R2dbcEntityTemplate.class),
            () -> Instant.parse("2026-07-14T10:00:00Z"),
            namespace -> UUID.nameUUIDFromBytes(namespace.getBytes()));
    }

    @Test
    void deterministicSignalAndSymptomClassifiersCoverEveryEnumValue() {
        Map<HealthSignalType, SymptomType> symptoms = Map.ofEntries(
            Map.entry(HealthSignalType.TOOL_LOOP, SymptomType.TOOL_LOOP),
            Map.entry(HealthSignalType.TOOL_FAILURE, SymptomType.TOOL_ERROR),
            Map.entry(HealthSignalType.CAPABILITY_MISMATCH, SymptomType.TOOL_ERROR),
            Map.entry(HealthSignalType.LOW_EVIDENCE, SymptomType.LOW_EVIDENCE),
            Map.entry(HealthSignalType.MEMORY_STALE, SymptomType.STALE_MEMORY),
            Map.entry(HealthSignalType.POLICY_VIOLATION, SymptomType.POLICY_FRICTION),
            Map.entry(HealthSignalType.APPROVAL_FRICTION, SymptomType.POLICY_FRICTION),
            Map.entry(HealthSignalType.LATENCY_SPIKE, SymptomType.TOKEN_OR_LATENCY_BLOAT),
            Map.entry(HealthSignalType.TOKEN_BLOAT, SymptomType.TOKEN_OR_LATENCY_BLOAT),
            Map.entry(HealthSignalType.MODEL_PROVIDER_ERROR, SymptomType.MODEL_PROVIDER_DEGRADATION),
            Map.entry(HealthSignalType.TASK_FAILURE, SymptomType.REPEATED_FAILURE),
            Map.entry(HealthSignalType.SKILL_REGRESSION, SymptomType.REPEATED_FAILURE));
        symptoms.forEach((signal, expected) -> assertThat(invoke(
            "symptomType", new Class<?>[]{HealthSignalType.class}, signal)).isEqualTo(expected));

        Map<SymptomType, DiagnosisCategory> categories = Map.of(
            SymptomType.TOOL_LOOP, DiagnosisCategory.TOOLING,
            SymptomType.TOOL_ERROR, DiagnosisCategory.TOOLING,
            SymptomType.STALE_MEMORY, DiagnosisCategory.MEMORY,
            SymptomType.POLICY_FRICTION, DiagnosisCategory.POLICY_APPROVAL,
            SymptomType.LOW_EVIDENCE, DiagnosisCategory.EVIDENCE_GATHERING,
            SymptomType.MODEL_PROVIDER_DEGRADATION, DiagnosisCategory.MODEL_PROVIDER,
            SymptomType.TOKEN_OR_LATENCY_BLOAT, DiagnosisCategory.WORKFLOW_DESIGN,
            SymptomType.REPEATED_FAILURE, DiagnosisCategory.WORKFLOW_DESIGN);
        categories.forEach((symptom, expected) -> assertThat(invoke(
            "category", new Class<?>[]{SymptomType.class}, symptom)).isEqualTo(expected));
    }

    @Test
    void diagnosisCopyClassifiersCoverEverySpecializedAndDefaultCase() {
        for (HealthSignalType type : HealthSignalType.values()) {
            assertThat((String) invoke("description",
                new Class<?>[]{HealthSignalType.class, int.class}, type, 2)).contains("2");
        }
        for (DiagnosisCategory category : DiagnosisCategory.values()) {
            assertThat((String) invoke("title", new Class<?>[]{DiagnosisCategory.class}, category))
                .isNotBlank();
            @SuppressWarnings("unchecked")
            List<String> causes = (List<String>) invoke(
                "probableCauses", new Class<?>[]{DiagnosisCategory.class}, category);
            assertThat(causes).isNotEmpty();
        }
        for (RepairActionType type : RepairActionType.values()) {
            assertThat((String) invoke("repairTitle", new Class<?>[]{RepairActionType.class}, type))
                .isNotBlank();
        }
    }

    @Test
    void severityAndSafeEnumHelpersCoverNullInvalidAndValidInputs() {
        assertThat(invoke("highestSeverity", new Class<?>[]{List.class}, List.of()))
            .isEqualTo(HealthSignalSeverity.INFO);
        assertThat(invoke("highestSeverity", new Class<?>[]{List.class}, List.of(
            HealthSignalSeverity.INFO, HealthSignalSeverity.WARNING,
            HealthSignalSeverity.ERROR, HealthSignalSeverity.CRITICAL)))
            .isEqualTo(HealthSignalSeverity.CRITICAL);
        for (HealthSignalSeverity severity : HealthSignalSeverity.values()) {
            assertThat((Integer) invoke("severityRank",
                new Class<?>[]{HealthSignalSeverity.class}, severity)).isPositive();
        }

        assertThat(invoke("safeSignalType", new Class<?>[]{String.class}, "TOOL_LOOP"))
            .isEqualTo(HealthSignalType.TOOL_LOOP);
        assertThat(invoke("safeSignalType", new Class<?>[]{String.class}, "bad"))
            .isEqualTo(HealthSignalType.TASK_FAILURE);
        assertThat(invoke("safeSignalType", new Class<?>[]{String.class}, (Object) null))
            .isEqualTo(HealthSignalType.TASK_FAILURE);
        assertThat(invoke("safeSeverity", new Class<?>[]{String.class}, "ERROR"))
            .isEqualTo(HealthSignalSeverity.ERROR);
        assertThat(invoke("safeSeverity", new Class<?>[]{String.class}, "bad"))
            .isEqualTo(HealthSignalSeverity.INFO);
        assertThat(invoke("safeSeverity", new Class<?>[]{String.class}, (Object) null))
            .isEqualTo(HealthSignalSeverity.INFO);
        assertThat(invoke("safeCategory", new Class<?>[]{String.class}, "MEMORY"))
            .isEqualTo(DiagnosisCategory.MEMORY);
        assertThat(invoke("safeCategory", new Class<?>[]{String.class}, "bad"))
            .isEqualTo(DiagnosisCategory.WORKFLOW_DESIGN);
        assertThat(invoke("safeCategory", new Class<?>[]{String.class}, (Object) null))
            .isEqualTo(DiagnosisCategory.WORKFLOW_DESIGN);
    }

    @Test
    void scoreAndStringHelpersCoverAllBoundaryConditions() {
        assertThat(invoke("clamp", new Class<?>[]{double.class}, -1.0d)).isEqualTo(0.0d);
        assertThat(invoke("clamp", new Class<?>[]{double.class}, 0.5d)).isEqualTo(0.5d);
        assertThat(invoke("clamp", new Class<?>[]{double.class}, 2.0d)).isEqualTo(1.0d);
        assertThat(invoke("containsAny", new Class<?>[]{String.class, String[].class}, null,
            new String[]{"a"})).isEqualTo(false);
        assertThat(invoke("containsAny", new Class<?>[]{String.class, String[].class}, "text",
            new String[]{"x", "e"})).isEqualTo(true);
        assertThat(invoke("containsAny", new Class<?>[]{String.class, String[].class}, "text",
            new String[]{"z", "y"})).isEqualTo(false);
        assertThat(invoke("normalize", new Class<?>[]{String.class}, (Object) null)).isEqualTo("");
        assertThat(invoke("normalize", new Class<?>[]{String.class}, "TeXT")).isEqualTo("text");
        assertThat(invoke("stringValue", new Class<?>[]{Object.class}, (Object) null)).isEqualTo("");
        assertThat(invoke("stringValue", new Class<?>[]{Object.class}, 42)).isEqualTo("42");
        assertThat(invoke("shortId", new Class<?>[]{UUID.class}, (Object) null)).isEqualTo("unknown");
        assertThat(invoke("shortId", new Class<?>[]{UUID.class},
            UUID.fromString("12345678-0000-0000-0000-000000000000"))).isEqualTo("12345678");
        assertThat(invoke("firstNonBlank", new Class<?>[]{String[].class}, (Object) null)).isEqualTo("");
        assertThat(invoke("firstNonBlank", new Class<?>[]{String[].class},
            (Object) new String[]{null, " ", " value "})).isEqualTo("value");
        assertThat(invoke("firstNonBlank", new Class<?>[]{String[].class},
            (Object) new String[]{null, " "})).isEqualTo("");
        assertThat(invoke("nullToValue", new Class<?>[]{String.class, String.class}, "value", "fallback"))
            .isEqualTo("value");
        assertThat(invoke("nullToValue", new Class<?>[]{String.class, String.class}, " ", "fallback"))
            .isEqualTo("fallback");
        assertThat(invoke("trimToNull", new Class<?>[]{String.class}, " value ")).isEqualTo("value");
        assertThat(invoke("trimToNull", new Class<?>[]{String.class}, " ")).isNull();
    }

    @Test
    void eventFrequencyUsesEveryFallbackKeyAndIgnoresBlankEvents() {
        assertThat(invoke("maxRepeatedEvent", new Class<?>[]{List.class}, (Object) null)).isEqualTo(0);
        assertThat(invoke("maxRepeatedEvent", new Class<?>[]{List.class}, List.of())).isEqualTo(0);
        List<Map<String, Object>> trace = List.of(
            Map.of("capabilityName", " TOOL "),
            Map.of("event", "TOOL"),
            Map.of("name", "name"),
            Map.of("type", "type"),
            Map.of("event", " "));
        assertThat(invoke("maxRepeatedEvent", new Class<?>[]{List.class}, trace)).isEqualTo(2);
    }

    @Test
    void verificationStatusCoversResolvedPartialAndRegressedOutcomes() {
        AgentHealthScan baseline = scan(4, 1);
        assertThat(status(baseline, scan(4, 0), 0.70d, 0.80d)).isEqualTo(DiagnosisStatus.RESOLVED);
        assertThat(status(baseline, scan(5, 1), 0.70d, 0.76d))
            .isEqualTo(DiagnosisStatus.PARTIALLY_RESOLVED);
        assertThat(status(baseline, scan(3, 1), 0.70d, 0.69d))
            .isEqualTo(DiagnosisStatus.PARTIALLY_RESOLVED);
        assertThat(status(baseline, scan(5, 1), 0.70d, 0.60d)).isEqualTo(DiagnosisStatus.REGRESSED);
    }

    private AgentHealthScan scan(int symptoms, int critical) {
        AgentHealthScan scan = new AgentHealthScan();
        scan.setSymptomCount(symptoms);
        scan.setCriticalCount(critical);
        return scan;
    }

    private DiagnosisStatus status(
        AgentHealthScan baseline,
        AgentHealthScan verification,
        double baselineScore,
        double verificationScore
    ) {
        return (DiagnosisStatus) invoke("verificationStatus",
            new Class<?>[]{AgentHealthScan.class, AgentHealthScan.class, double.class, double.class},
            baseline, verification, baselineScore, verificationScore);
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentDoctorService.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(service, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
