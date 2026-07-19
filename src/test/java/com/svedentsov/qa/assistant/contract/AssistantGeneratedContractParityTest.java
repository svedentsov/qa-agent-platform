package com.svedentsov.qa.assistant.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.generated.AssistantContractSchema;
import com.svedentsov.qa.assistant.contract.generated.AssistantTrustScoreReportContract;
import com.svedentsov.qa.assistant.contract.generated.AssistantTurnCommandContract;
import com.svedentsov.qa.assistant.contract.generated.AssistantTurnEventContract;
import com.svedentsov.qa.optimization.model.TrustScoreReport;
import com.svedentsov.qa.orchestration.support.EffectiveGradlePolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantGeneratedContractParityTest {

    private static final Pattern TYPESCRIPT_FIELD = Pattern.compile("(?m)^\\s{2}([A-Za-z0-9_]+)(\\?)?:");

    @Test
    void generatedSchemaEnumsAndImplementedShapesMatchRuntimeContracts() throws Exception {
        JsonNode schema = new ObjectMapper().readTree(Path.of(
                "src/main/resources/assistant-contract/v1/assistant-contract-v1.schema.json").toFile());

        assertThat(AssistantContractSchema.SCHEMA_VERSION).isEqualTo(1);
        assertThat(enumNames(AssistantTurnOutcome.values())).isEqualTo(AssistantContractSchema.TURN_OUTCOMES);
        assertThat(enumNames(AssistantErrorCode.values())).isEqualTo(AssistantContractSchema.ERROR_CODES);
        assertThat(schema.at("/$defs/traceEvent/enum/0").asText())
                .isEqualTo(AssistantContractSchema.ROUTE_RECOMMENDED);
        assertThat(AssistantTurnCommandContract.class).isAssignableFrom(AssistantTurnCommand.class);
        assertThat(AssistantTurnEventContract.class).isAssignableFrom(TurnEventEnvelope.class);
        assertThat(AssistantTrustScoreReportContract.class).isAssignableFrom(TrustScoreReport.class);
    }

    @Test
    void everyTypescriptObjectFieldComesFromTheSameSchemaAsJava() throws Exception {
        JsonNode schema = new ObjectMapper().readTree(Path.of(
                "src/main/resources/assistant-contract/v1/assistant-contract-v1.schema.json").toFile());
        String typescript = Files.readString(Path.of(
                "src/main/resources/frontend/src/generated/assistantContract.ts"));

        assertThat(interfaceFields(typescript, "TrustScoreReport"))
                .isEqualTo(propertyNames(schema.at("/$defs/trustScoreReport/properties")));
        assertThat(interfaceFields(typescript, "AssistantTurnCommand"))
                .isEqualTo(propertyNames(schema.at("/$defs/turnCommand/properties")));
        assertThat(interfaceFields(typescript, "AssistantTurnEventEnvelope"))
                .isEqualTo(propertyNames(schema.at("/$defs/turnEventEnvelope/properties")));
        assertThat(requiredInterfaceFields(typescript, "TrustScoreReport"))
                .isEqualTo(arrayValues(schema.at("/$defs/trustScoreReport/required")));
        assertThat(requiredInterfaceFields(typescript, "AssistantTurnCommand"))
                .isEqualTo(arrayValues(schema.at("/$defs/turnCommand/required")));
        assertThat(requiredInterfaceFields(typescript, "AssistantTurnEventEnvelope"))
                .isEqualTo(arrayValues(schema.at("/$defs/turnEventEnvelope/required")));

        String build = EffectiveGradlePolicy.load().fragment("qa-platform-assistant-contracts.gradle");
        assertThat(build).contains(
                "def tsEventFields = defs.turnEventEnvelope.properties.collect",
                "def requiredTrust = (defs.trustScoreReport.required ?: []) as Set",
                "def requiredEvent = (defs.turnEventEnvelope.required ?: []) as Set",
                "${tsEventFields}"
        );
    }

    private Set<String> enumNames(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toUnmodifiableSet());
    }

    private Set<String> interfaceFields(String source, String interfaceName) {
        Matcher fields = interfaceFieldMatcher(source, interfaceName);
        Set<String> names = new HashSet<>();
        while (fields.find()) {
            names.add(fields.group(1));
        }
        return Set.copyOf(names);
    }

    private Set<String> requiredInterfaceFields(String source, String interfaceName) {
        Matcher fields = interfaceFieldMatcher(source, interfaceName);
        Set<String> names = new HashSet<>();
        while (fields.find()) {
            if (fields.group(2) == null) {
                names.add(fields.group(1));
            }
        }
        return Set.copyOf(names);
    }

    private Matcher interfaceFieldMatcher(String source, String interfaceName) {
        int declaration = source.indexOf("interface " + interfaceName);
        assertThat(declaration).isNotNegative();
        int openingBrace = source.indexOf('{', declaration);
        int closingBrace = source.indexOf("\n}", openingBrace);
        assertThat(openingBrace).isNotNegative();
        assertThat(closingBrace).isGreaterThan(openingBrace);
        return TYPESCRIPT_FIELD.matcher(source.substring(openingBrace + 1, closingBrace));
    }

    private Set<String> propertyNames(JsonNode properties) {
        Set<String> names = new HashSet<>();
        properties.fieldNames().forEachRemaining(names::add);
        return Set.copyOf(names);
    }

    private Set<String> arrayValues(JsonNode array) {
        Set<String> values = new HashSet<>();
        array.forEach(value -> values.add(value.asText()));
        return Set.copyOf(values);
    }
}
