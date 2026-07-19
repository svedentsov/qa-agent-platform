package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J5SecurityContextApiDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsOnlyUserMeaningfulInlineFieldsAndDerivesAllBindingsLater() throws Exception {
        var request = J5SecurityContextApiDtos.create(mapper.readTree(inlineJson()));

        assertThat(request.profileId()).isEqualTo("security-sandbox-a");
        assertThat(request.inlineInput().openApi().endpoints()).hasSize(1);
        assertThat(request.inlineInput().accessPolicy().rules()).hasSize(1);
        assertThat(request.sourceId()).isNull();
    }

    @Test
    void acceptsAnExactPreviouslyStoredSourceSelector() throws Exception {
        var request = J5SecurityContextApiDtos.create(mapper.readTree("""
                {
                  "profileId":"security-sandbox-a",
                  "mode":"STORED_SOURCE",
                  "sourceId":"00000000-0000-0000-0000-000000000123",
                  "idempotencyKey":"j5-context-2"
                }
                """));

        assertThat(request.sourceId().toString())
                .isEqualTo("00000000-0000-0000-0000-000000000123");
        assertThat(request.inlineInput()).isNull();
    }

    @Test
    void rejectsEnvironmentCoordinatesSecretsAndClientSuppliedDerivedHashes() throws Exception {
        assertThatThrownBy(() -> J5SecurityContextApiDtos.create(mapper.readTree(
                inlineJson().replace("orders-api", "https://prod.invalid"))))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J5_CONTEXT_SECRET_OR_ADDRESS_FORBIDDEN");

        assertThatThrownBy(() -> J5SecurityContextApiDtos.create(mapper.readTree(
                inlineJson().replace(
                        "\"idempotencyKey\":\"j5-context-1\"",
                        "\"environmentUrl\":\"hidden\",\"idempotencyKey\":\"j5-context-1\""))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J5_CONTEXT_REQUEST_SHAPE_INVALID");

        assertThatThrownBy(() -> J5SecurityContextApiDtos.create(mapper.readTree(
                inlineJson().replace(
                        "\"specificationVersion\":\"1.0\"",
                        "\"specificationVersion\":\"1.0\",\"documentHash\":\""
                                + "a".repeat(64) + "\""))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J5_CONTEXT_OPENAPI_SHAPE_INVALID");
    }

    static String inlineJson() {
        return """
                {
                  "profileId":"security-sandbox-a",
                  "mode":"INLINE",
                  "sourceLabel":"Orders API, commit 0123456",
                  "openApi":{
                    "specificationId":"orders-api",
                    "specificationVersion":"1.0",
                    "endpoints":[{
                      "operationId":"getOrder",
                      "pathTemplate":"/orders/{orderId}",
                      "method":"GET",
                      "sensitivity":"SENSITIVE",
                      "requestSchemaHash":"",
                      "responseSchemaHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                      "pathParameters":["orderId"],
                      "resourceIdentifierParameters":["orderId"]
                    }]
                  },
                  "code":{
                    "repositoryId":"orders-service",
                    "commitHash":"0123456789012345678901234567890123456789",
                    "files":[{
                      "path":"src/main/java/OrdersController.java",
                      "contentHash":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
                    }]
                  },
                  "accessPolicy":{
                    "rules":[{
                      "ruleId":"orders-own-read",
                      "operationId":"getOrder",
                      "effect":"ALLOW",
                      "principal":"ORDER_READER",
                      "resourceBoundary":"OWN_RESOURCE",
                      "certainty":"CONFIRMED",
                      "criticality":"HIGH",
                      "evidenceKind":"CODE_RULE"
                    }],
                    "unknownOperationIds":[]
                  },
                  "idempotencyKey":"j5-context-1"
                }
                """;
    }
}
