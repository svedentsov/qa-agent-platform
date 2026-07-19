package com.svedentsov.qa.orchestration.architecture;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.EvaluationResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Files;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationArchitectureBaselineTest {

    private static com.tngtech.archunit.core.domain.JavaClasses classes;
    private static JsonNode baseline;

    @BeforeAll
    static void importArchitecture() throws Exception {
        classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages(
                "com.svedentsov.qa.orchestration", "com.svedentsov.qa.assistant.contract");
        baseline = new ObjectMapper().readTree(Path.of(
                "config/architecture/orchestration-baseline.json").toFile());
    }

    @Test
    void neutralAssistantContractHasNoRuntimeOrFrameworkDependencies() {
        noClasses().that().resideInAPackage("com.svedentsov.qa.assistant.contract..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.svedentsov.qa.orchestration..", "org.springframework..",
                        "com.fasterxml.jackson..", "io.r2dbc..")
                .check(classes);
    }

    @Test
    void pureRuntimeStateMachineHasNoFrameworkOrOuterRuntimeDependencies() {
        noClasses().that().resideInAPackage("com.svedentsov.qa.orchestration.runtime.state..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "com.fasterxml.jackson..", "io.r2dbc..", "reactor..",
                        "com.svedentsov.qa.orchestration.runtime.loop..",
                        "com.svedentsov.qa.orchestration.runtime.execution..",
                        "com.svedentsov.qa.orchestration.runtime.transcript..")
                .check(classes);
    }

    @Test
    void rootPackagesCannotGrow() {
        Path sourceRoot = Path.of("src/main/java/com/svedentsov/qa/orchestration");
        long rootRuntime = javaFiles(sourceRoot.resolve("runtime"), false);
        long rootOrchestration = javaFiles(sourceRoot, false);
        assertThat(rootRuntime).isLessThanOrEqualTo(baseline.path("rootRuntimeTypesMax").asLong());
        assertThat(rootOrchestration).isLessThanOrEqualTo(baseline.path("rootOrchestrationTypesMax").asLong());
    }

    private long javaFiles(Path directory, boolean recursive) {
        try (var paths = recursive ? Files.walk(directory) : Files.list(directory)) {
            return paths.filter(path -> path.toString().endsWith(".java")).count();
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    @Test
    void runtimeSlicesAreFreeOfCycles() {
        EvaluationResult result = slices().matching("com.svedentsov.qa.orchestration.runtime.(*)..")
                .should().beFreeOfCycles().evaluate(classes);
        var cycleDetails = result.getFailureReport().getDetails();
        int violations = cycleDetails.size();
        System.out.println("ORCHESTRATION_RUNTIME_CYCLE_VIOLATIONS=" + violations);
        if (violations > 0) {
            cycleDetails.forEach(detail -> System.out.println("ORCHESTRATION_RUNTIME_CYCLE=" + detail));
        }
        assertThat(violations).isZero();
    }
}
