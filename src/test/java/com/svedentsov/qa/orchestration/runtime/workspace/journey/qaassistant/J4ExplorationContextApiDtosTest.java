package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J4ExplorationContextApiDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsTheExactUserCharterAndRejectsHiddenScopeOrDuplicateChecks() throws Exception {
        var request = J4ExplorationContextApiDtos.create(mapper.readTree("""
                {"objective":" Проверить оформление заказа ",
                 "startUrl":" http://127.0.0.1:8080/checkout ",
                 "expectedChecks":["Корзина сохраняется","Цена рассчитана"],
                 "stopConditions":["Выход за разрешённый адрес"],
                 "timeboxMinutes":20,
                 "idempotencyKey":"j4-charter-1"}
                """));

        assertThat(request.objective()).isEqualTo("Проверить оформление заказа");
        assertThat(request.startUrl()).isEqualTo("http://127.0.0.1:8080/checkout");
        assertThat(request.expectedChecks()).containsExactly(
                "Корзина сохраняется", "Цена рассчитана");

        assertThatThrownBy(() -> J4ExplorationContextApiDtos.create(mapper.readTree("""
                {"objective":"Проверить оформление заказа",
                 "startUrl":"http://127.0.0.1:8080/checkout",
                 "expectedChecks":["Цена рассчитана"],
                 "stopConditions":["Стоп"],"timeboxMinutes":20,
                 "idempotencyKey":"j4-charter-1","tenantId":"foreign"}
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SHAPE_INVALID");
        assertThatThrownBy(() -> J4ExplorationContextApiDtos.create(mapper.readTree("""
                {"objective":"Проверить оформление заказа",
                 "startUrl":"http://127.0.0.1:8080/checkout",
                 "expectedChecks":["Цена рассчитана","Цена рассчитана"],
                 "stopConditions":["Стоп"],"timeboxMinutes":20,
                 "idempotencyKey":"j4-charter-1"}
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expectedChecks_DUPLICATED");
    }
}
