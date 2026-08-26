package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;

final class PushMigrationContractJson {

    private PushMigrationContractJson() {
    }

    static JsonNode withoutRetiredLaunchInputs(JsonNode source) {
        JsonNode clean = source.deepCopy();
        ArrayNode inputs = (ArrayNode) clean.withArray("inputs");
        for (int index = inputs.size() - 1; index >= 0; index--) {
            String inputSource = inputs.get(index).path("source").asText();
            if ("LOCALE".equals(inputSource)
                || "CAMPAIGN_TYPE".equals(inputSource)) {
                inputs.remove(index);
            }
        }
        return clean;
    }
}
