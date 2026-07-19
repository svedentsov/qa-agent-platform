package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J6TestDataContextApiDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsOnlyMetadataNeededForTheSyntheticPath() throws Exception {
        var request = J6TestDataContextApiDtos.create(mapper.readTree("""
                {
                  "purpose": "Данные для проверки оформления заказа",
                  "strategy": "SYNTHETIC",
                  "requestedRows": 25,
                  "retentionHours": 12,
                  "fields": [
                    {"name":"record_id","type":"UUID","required":true,"sensitive":false},
                    {"name":"display_name","type":"STRING","required":true,"sensitive":true}
                  ],
                  "testId": "checkout-api-test",
                  "idempotencyKey": "j6-context-request-1"
                }
                """));

        assertThat(request.requestedRows()).isEqualTo(25);
        assertThat(request.retentionHours()).isEqualTo(12);
        assertThat(request.fields()).hasSize(2);
        assertThat(request.fields().get(1).sensitive()).isTrue();
    }

    @Test
    void refusesRowsSqlAddressesAndCredentialsAtTheBoundary() throws Exception {
        assertThatThrownBy(() -> J6TestDataContextApiDtos.create(mapper.readTree("""
                {
                  "purpose": "SELECT * FROM users at https://prod.invalid password=secret",
                  "strategy": "SYNTHETIC",
                  "requestedRows": 1,
                  "retentionHours": 1,
                  "fields": [{"name":"id","type":"UUID","required":true,"sensitive":false}],
                  "testId": "test-1",
                  "idempotencyKey": "j6-context-request-2"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_SECRET_QUERY_OR_ADDRESS_FORBIDDEN");

        assertThatThrownBy(() -> J6TestDataContextApiDtos.create(mapper.readTree("""
                {
                  "purpose": "Данные для теста",
                  "strategy": "SYNTHETIC",
                  "requestedRows": 1,
                  "retentionHours": 1,
                  "fields": [{"name":"id","type":"UUID","required":true,"sensitive":false}],
                  "testId": "test-1",
                  "idempotencyKey": "j6-context-request-3",
                  "rows": [{"id":"real-value"}]
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_CONTEXT_REQUEST_SHAPE_INVALID");
    }

    @Test
    void refusesUnavailableRealDataStrategies() throws Exception {
        assertThatThrownBy(() -> J6TestDataContextApiDtos.create(mapper.readTree("""
                {
                  "purpose": "Данные для теста",
                  "strategy": "MASKED",
                  "requestedRows": 1,
                  "retentionHours": 1,
                  "fields": [{"name":"id","type":"UUID","required":true,"sensitive":false}],
                  "testId": "test-1",
                  "idempotencyKey": "j6-context-request-4"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_REAL_DATA_STRATEGY_UNAVAILABLE");
    }

    @Test
    void refusesDuplicateFields() throws Exception {
        assertThatThrownBy(() -> J6TestDataContextApiDtos.create(mapper.readTree("""
                {
                  "purpose": "Данные для теста",
                  "strategy": "SYNTHETIC",
                  "requestedRows": 1,
                  "retentionHours": 1,
                  "fields": [
                    {"name":"id","type":"UUID","required":true,"sensitive":false},
                    {"name":"id","type":"STRING","required":false,"sensitive":false}
                  ],
                  "testId": "test-1",
                  "idempotencyKey": "j6-context-request-5"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_CONTEXT_FIELD_DUPLICATED");
    }
}
