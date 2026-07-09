package com.svedentsov.qa.agent.testing.tools;

import com.svedentsov.qa.agent.testing.model.GeneratedApiTest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpecToTestConverterTest {

    private final SpecToTestConverter converter = new SpecToTestConverter();

    @Test
    void shouldGenerateTestsFromProvidedOpenApiPaths() {
        String spec = """
                openapi: 3.0.3
                info:
                  title: Payment API
                  version: 1.0.0
                paths:
                  /payments:
                    post:
                      summary: Create payment
                      operationId: createPayment
                      requestBody:
                        required: true
                        content:
                          application/json:
                            schema:
                              type: object
                              properties:
                                amount:
                                  type: number
                                currency:
                                  type: string
                                cardToken:
                                  type: string
                      responses:
                        '201':
                          description: Payment created
                  /payments/{paymentId}:
                    get:
                      summary: Get payment status
                      operationId: getPaymentStatus
                      parameters:
                        - name: paymentId
                          in: path
                          required: true
                          schema:
                            type: string
                      responses:
                        '200':
                          description: Payment status
                """;

        List<GeneratedApiTest> tests = converter.generateTests(
                spec,
                null,
                "restassured",
                "com.example.payments"
        ).block();

        assertThat(tests).isNotNull();
        assertThat(tests).hasSize(2);
        assertThat(tests).extracting(GeneratedApiTest::getClassName)
                .containsOnly("PaymentAPITest");
        assertThat(tests).extracting(GeneratedApiTest::getEndpoint)
                .containsExactlyInAnyOrder("/payments", "/payments/{paymentId}")
                .doesNotContain("/api/agents");
        assertThat(tests).extracting(GeneratedApiTest::getMethodName)
                .containsExactlyInAnyOrder("testCreatePayment", "testGetPaymentStatus");

        GeneratedApiTest postPayment = tests.stream()
                .filter(test -> "/payments".equals(test.getEndpoint()))
                .findFirst()
                .orElseThrow();
        assertThat(postPayment.getHttpMethod()).isEqualTo("POST");
        assertThat(postPayment.getAssertions()).extracting(GeneratedApiTest.Assertion::getExpected)
                .contains("201");
        assertThat(postPayment.getCode())
                .contains(".post(\"/payments\")")
                .contains(".statusCode(201)")
                .contains("cardToken");

        GeneratedApiTest getPayment = tests.stream()
                .filter(test -> "/payments/{paymentId}".equals(test.getEndpoint()))
                .findFirst()
                .orElseThrow();
        assertThat(getPayment.getCode())
                .contains(".pathParam(\"paymentId\", \"sample-paymentId\")")
                .contains(".get(\"/payments/{paymentId}\")")
                .contains(".statusCode(200)");
    }
}
