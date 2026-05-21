package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContract;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractField;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class SignalContractSchemaMaterializer {

    private final AgentOpsJsonService jsonService;
    private final ObjectMapper objectMapper;

    public AgentOpsSignalContractVersion applySchema(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion version,
            List<AgentOpsSignalContractField> fields
    ) {
        Map<String, Object> schema = materialize(contract, version, fields);
        version.setJsonSchema(jsonService.toJson(schema));
        version.setFieldCount(fields.size());
        version.setRequiredCount((int) fields.stream().filter(AgentOpsSignalContractField::isRequired).count());
        version.setSchemaHash(hash(schema));
        return version;
    }

    public Map<String, Object> materialize(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion version,
            List<AgentOpsSignalContractField> fields
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = fields.stream()
                .filter(AgentOpsSignalContractField::isRequired)
                .map(AgentOpsSignalContractField::getFieldPath)
                .toList();

        for (AgentOpsSignalContractField field : fields) {
            Map<String, Object> property = new LinkedHashMap<>();
            property.put("type", field.getJsonType());
            if (field.getFormat() != null && !field.getFormat().isBlank()) {
                property.put("format", field.getFormat());
            }
            if (field.getDescription() != null && !field.getDescription().isBlank()) {
                property.put("description", field.getDescription());
            }
            List<String> enumValues = jsonService.toStringList(field.getEnumValues());
            if (!enumValues.isEmpty()) {
                property.put("enum", enumValues);
            }
            properties.put(field.getFieldPath(), property);
        }

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        schema.put("title", contract.getDisplayName() + " " + version.getVersion());
        schema.put("type", "object");
        schema.put("required", required);
        schema.put("properties", properties);
        return schema;
    }

    private String hash(Map<String, Object> schema) {
        try {
            byte[] payload = objectMapper.writeValueAsBytes(schema);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            return Integer.toHexString(schema.toString().getBytes(StandardCharsets.UTF_8).length);
        }
    }
}
