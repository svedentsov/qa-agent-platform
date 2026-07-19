package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaIntentCatalogTest {

    @Test
    void exposesSevenUnderstandableQaTasksWithoutInternalAgentNames() {
        var options = new QaIntentCatalog().options();
        String visibleText = options.toString().toLowerCase();

        assertEquals(7, options.size());
        assertEquals(
            Set.of("J1", "J2", "J3", "J4", "J5", "J6", "J7"),
            Set.copyOf(options.stream().map(item -> item.journeyCode()).toList())
        );
        assertTrue(visibleText.contains("требован"));
        assertTrue(visibleText.contains("регрес"));
        assertTrue(visibleText.contains("релиз"));
        assertFalse(visibleText.contains("autonomous-developer"));
        assertFalse(visibleText.contains("agentid"));
        assertFalse(visibleText.contains("quality-gate-agent"));
    }
}
