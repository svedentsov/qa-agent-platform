package com.example.ragollama.agent.codegeneration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Модель распарсенного Java класса.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParsedClass {
    
    private String className;
    private String fullName;
    private String packageName;
    private String superClass;
    private List<String> interfaces;
    private List<MethodInfo> methods;
    private List<FieldInfo> fields;
    private List<String> imports;
    private List<String> classAnnotations;
    private String classJavaDoc;
    private String accessModifier;
    private boolean isAbstract;
    private boolean isInterface;
    private boolean isEnum;
    private Map<String, Object> gitBlame;
}