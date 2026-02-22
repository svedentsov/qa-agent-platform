package com.example.ragollama.agent.codegeneration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Модель информации о методе Java класса.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MethodInfo {
    
    private String name;
    private String returnType;
    private List<ParameterInfo> parameters;
    private List<String> annotations;
    private List<String> exceptions;
    private String accessModifier;
    private boolean isStatic;
    private boolean isFinal;
    private boolean isAbstract;
    private boolean isSynchronized;
    private String javaDoc;
    private int startLine;
    private int endLine;
    private String body;
    private String lastCommitSha;
    private String lastCommitAuthor;
    private String lastCommitDate;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParameterInfo {
        private String name;
        private String type;
        private List<String> annotations;
    }
}