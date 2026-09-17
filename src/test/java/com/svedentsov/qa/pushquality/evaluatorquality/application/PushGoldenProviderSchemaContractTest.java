package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Generated values live only in RAM; assertions emit booleans, never test inputs. */
class PushGoldenProviderSchemaContractTest {
    private final ObjectMapper mapper=new ObjectMapper();
    private final SchemaRegistry schemas=SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7);

    @Test
    void controlKeepsExactTenThousandCodePointLimitIncludingNullableFields() {
        var planner=new PushGoldenNativeControlPlanner(null,null,null,new PushGoldenInferenceProtocol(),mapper);
        var schema=planner.schema(List.of(new PushGoldenNativeControlPort.Member(1,"PASS",0,null,null,0)));
        var properties=schema.path("properties").path("rows").path("items").path("oneOf").get(0).path("properties");
        for (String field:List.of("title","body","rationale","insightTitle","insightDescription")) {
            var current=(ObjectNode)properties.get(field);
            var original=current.deepCopy(); original.remove("not"); original.put("maxLength",10000);
            assertEquivalent(current,original,10000);
            assertThat(current.has("maxLength")).isFalse();
        }
    }

    @Test
    void reviewerKeepsNonBlankAndTwoThousandCodePointLimitWithoutUnsafeGbnfPattern() {
        var protocol=new PushGoldenReviewPacketProtocol(mapper);
        var schema=protocol.responseSchema(List.of(new PushGoldenReviewPacketPort.Member(1,UUID.randomUUID(),
            UUID.randomUUID(),"case_"+"a".repeat(32),"a".repeat(64))));
        var current=(ObjectNode)schema.path("properties").path("decisions").path("items").path("properties").path("rationale");
        var original=current.deepCopy(); original.remove("not"); original.put("maxLength",2000).put("pattern","\\S");
        assertEquivalent(current,original,2000);
        assertThat(current.has("maxLength") || current.has("pattern")).isFalse();
    }

    private void assertEquivalent(JsonNode current,JsonNode original,int limit) {
        var actualValidator=schemas.getSchema(current);
        var originalValidator=schemas.getSchema(original);
        String codePoint=Character.toString(0x1F600);
        for (JsonNode value:List.of(mapper.nullNode(),mapper.getNodeFactory().numberNode(1),
            mapper.getNodeFactory().textNode(""),mapper.getNodeFactory().textNode(" \t\n\r"),
            mapper.getNodeFactory().textNode(" \n"+codePoint+" \t"),
            mapper.getNodeFactory().textNode(codePoint.repeat(limit-1)),
            mapper.getNodeFactory().textNode(codePoint.repeat(limit)),
            mapper.getNodeFactory().textNode(codePoint.repeat(limit+1)))) {
            assertThat(actualValidator.validate(value).isEmpty()).isEqualTo(originalValidator.validate(value).isEmpty());
        }
    }
}
