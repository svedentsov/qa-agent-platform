package com.svedentsov.qa.knowledge.agent.api;

import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentCatalog;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentDefinition;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentLevel;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/knowledge/agents")
@RequiredArgsConstructor
@Tag(name = "Каталог knowledge-агентов", description = "Product-ready каталог L4/L3/L2 агентов декомпозиции аналитики")
public class KnowledgeAgentCatalogController {

    private final KnowledgeAgentCatalog catalog;

    @GetMapping("/catalog")
    @Operation(summary = "Получить каталог knowledge-агентов декомпозиции")
    public List<KnowledgeAgentDefinition> listAgents(@RequestParam(required = false) KnowledgeAgentLevel level) {
        if (level == null) {
            return catalog.definitions();
        }
        return catalog.definitions(level);
    }
}
