package com.svedentsov.qa.agent.performance.tool;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PerformanceAntiPatternDetectorTest {

    private final PerformanceAntiPatternDetector detector = new PerformanceAntiPatternDetector();

    @Test
    void detectsRepositoryCallUsingConventionalLowerCamelCaseName() {
        String code = """
                package com.acme;

                class OrderService {
                    private OrderRepository orderRepository;

                    void loadOrders(Iterable<Long> ids) {
                        for (Long id : ids) {
                            orderRepository.findById(id);
                        }
                    }
                }
                """;

        assertThat(detector.detectDbCallsInLoops(code))
                .singleElement()
                .satisfies(occurrence -> {
                    assertThat(occurrence.getType()).isEqualTo("DB_CALL_IN_LOOP");
                    assertThat(occurrence.getCodeSnippet()).contains("orderRepository.findById(id)");
                });
    }
}
