package com.example.ragollama.ingestion.splitter;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.body.MethodDeclaration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
@Order(10)
@Slf4j
public class JavaCodeSplitterStrategy implements DocumentSplitterStrategy {

    private final JavaParser javaParser;

    public JavaCodeSplitterStrategy() {
        this.javaParser = new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
    }

    @Override
    public boolean supports(Document document) {
        Object source = document.getMetadata().get("source");
        return source instanceof String && ((String) source).endsWith(".java");
    }

    @Override
    public List<Document> split(Document document, SplitterConfig config) {
        log.debug("Processing JavaCodeSplitterStrategy for: {}", document.getMetadata().get("source"));
        return javaParser.parse(document.getText()).getResult()
                .map(cu -> cu.findAll(MethodDeclaration.class).stream()
                        .filter(MethodDeclaration::isPublic)
                        .map(method -> {
                            Map<String, Object> newMetadata = new java.util.HashMap<>(document.getMetadata());
                            newMetadata.put("method_name", method.getNameAsString());
                            newMetadata.put("start_line", method.getBegin().map(p -> p.line).orElse(-1));
                            return new Document(method.toString(), newMetadata);
                        })
                        .collect(Collectors.toList()))
                .orElseGet(() -> {
                    log.warn("Failed to parse Java code for: {}. Single chunk fallback.", document.getMetadata().get("source"));
                    return List.of(document);
                });
    }

    @Override
    public int getOrder() {
        return 10;
    }
}
