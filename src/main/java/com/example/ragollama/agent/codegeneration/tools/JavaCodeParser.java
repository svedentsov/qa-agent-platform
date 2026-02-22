package com.example.ragollama.agent.codegeneration.tools;

import com.example.ragollama.agent.codegeneration.model.FieldInfo;
import com.example.ragollama.agent.codegeneration.model.MethodInfo;
import com.example.ragollama.agent.codegeneration.model.ParsedClass;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Парсер Java файлов.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JavaCodeParser {

    // Patterns for parsing
    private static final Pattern PACKAGE_PATTERN = Pattern.compile("package\\s+([a-zA-Z0-9_.]+);");
    private static final Pattern CLASS_PATTERN = Pattern.compile("(?:public|private|protected)?\\s*(?:abstract|final)?\\s*(?:class|interface|enum)\\s+([a-zA-Z0-9_]+)(?:\\s+extends\\s+([a-zA-Z0-9_<>?, ]+))?(?:\\s+implements\\s+([a-zA-Z0-9_<>?, ]+))?\\s*\\{");
    private static final Pattern METHOD_PATTERN = Pattern.compile("(?:@\\w+(?:\\([^)]*\\))?\\s*)*(public|private|protected)\\s+(?:static\\s+)?(?:final\\s+)?(?:synchronized\\s+)?([a-zA-Z0-9_<>?\\[\\], ]+)\\s+([a-zA-Z0-9_]+)\\s*\\(([^)]*)\\)(?:\\s+throws\\s+([a-zA-Z0-9_, ]+))?");
    private static final Pattern FIELD_PATTERN = Pattern.compile("(?:@\\w+(?:\\([^)]*\\))?\\s*)*(?:private|public|protected)\\s+(?:static\\s+)?(?:final\\s+)?(?:transient\\s+)?(?:volatile\\s+)?([a-zA-Z0-9_<>?\\[\\], ]+)\\s+([a-zA-Z0-9_]+)(?:\\s*=\\s*([^;]+))?;");
    private static final Pattern IMPORT_PATTERN = Pattern.compile("import\\s+([a-zA-Z0-9_.]+(?:\\.\\*)?);");
    private static final Pattern ANNOTATION_PATTERN = Pattern.compile("@([a-zA-Z0-9_]+)(?:\\([^)]*\\))?");
    private static final Pattern JAVADOC_PATTERN = Pattern.compile("/\\*\\*([\\s\\S]*?)\\*/");

    /**
     * Парсит Java файл.
     */
    public Mono<ParsedClass> parse(String filePath, String content, String repository, boolean includeGitBlame) {
        log.debug("Парсинг Java файла: {}", filePath);

        if (content == null || content.isEmpty()) {
            return Mono.just(ParsedClass.builder().className("Unknown").build());
        }

        return Mono.fromCallable(() -> parseContent(content, filePath, includeGitBlame));
    }

    private ParsedClass parseContent(String content, String filePath, boolean includeGitBlame) {
        // Extract package
        String packageName = extractPackage(content);
        
        // Extract imports
        List<String> imports = extractImports(content);
        
        // Extract class info
        String className = extractClassName(content);
        String fullName = packageName != null ? packageName + "." + className : className;
        
        // Extract class annotations
        List<String> classAnnotations = extractClassAnnotations(content);
        
        // Extract superclass and interfaces
        String superClass = extractSuperClass(content);
        List<String> interfaces = extractInterfaces(content);
        
        // Extract fields
        List<FieldInfo> fields = extractFields(content);
        
        // Extract methods
        List<MethodInfo> methods = extractMethods(content);
        
        // Determine class modifiers
        boolean isAbstract = content.contains(" abstract class ") || content.contains("abstract class " + className);
        boolean isInterface = content.contains("interface " + className);
        boolean isEnum = content.contains("enum " + className);
        
        return ParsedClass.builder()
                .className(className)
                .fullName(fullName)
                .packageName(packageName)
                .superClass(superClass)
                .interfaces(interfaces)
                .imports(imports)
                .classAnnotations(classAnnotations)
                .methods(methods)
                .fields(fields)
                .isAbstract(isAbstract)
                .isInterface(isInterface)
                .isEnum(isEnum)
                .accessModifier(extractClassAccessModifier(content))
                .build();
    }

    private String extractPackage(String content) {
        Matcher matcher = PACKAGE_PATTERN.matcher(content);
        return matcher.find() ? matcher.group(1) : null;
    }

    private List<String> extractImports(String content) {
        List<String> imports = new ArrayList<>();
        Matcher matcher = IMPORT_PATTERN.matcher(content);
        while (matcher.find()) {
            imports.add(matcher.group(1));
        }
        return imports;
    }

    private String extractClassName(String content) {
        Matcher matcher = CLASS_PATTERN.matcher(content);
        return matcher.find() ? matcher.group(1) : "Unknown";
    }

    private String extractSuperClass(String content) {
        Matcher matcher = CLASS_PATTERN.matcher(content);
        if (matcher.find() && matcher.group(2) != null) {
            return matcher.group(2).trim();
        }
        return null;
    }

    private List<String> extractInterfaces(String content) {
        Matcher matcher = CLASS_PATTERN.matcher(content);
        if (matcher.find() && matcher.group(3) != null) {
            return Arrays.asList(matcher.group(3).split(",\\s*"));
        }
        return Collections.emptyList();
    }

    private List<String> extractClassAnnotations(String content) {
        List<String> annotations = new ArrayList<>();
        // Find class declaration position
        Matcher classMatcher = CLASS_PATTERN.matcher(content);
        if (classMatcher.find()) {
            int classStart = classMatcher.start();
            String beforeClass = content.substring(0, classStart);
            Matcher annotationMatcher = ANNOTATION_PATTERN.matcher(beforeClass);
            while (annotationMatcher.find()) {
                annotations.add(annotationMatcher.group(1));
            }
        }
        return annotations;
    }

    private String extractClassAccessModifier(String content) {
        Matcher classMatcher = CLASS_PATTERN.matcher(content);
        if (classMatcher.find()) {
            int classStart = classMatcher.start();
            String beforeClass = content.substring(Math.max(0, classStart - 100), classStart);
            if (beforeClass.contains("public ")) return "public";
            if (beforeClass.contains("private ")) return "private";
            if (beforeClass.contains("protected ")) return "protected";
        }
        return "package-private";
    }

    private List<FieldInfo> extractFields(String content) {
        List<FieldInfo> fields = new ArrayList<>();
        Matcher matcher = FIELD_PATTERN.matcher(content);
        
        while (matcher.find()) {
            String type = matcher.group(1).trim();
            String name = matcher.group(2).trim();
            String defaultValue = matcher.group(3) != null ? matcher.group(3).trim() : null;
            
            // Extract annotations for this field
            int fieldStart = matcher.start();
            String beforeField = content.substring(Math.max(0, fieldStart - 200), fieldStart);
            List<String> annotations = extractAnnotationsFromText(beforeField);
            
            // Determine modifiers
            String fullMatch = matcher.group(0);
            String accessModifier = extractAccessModifier(fullMatch);
            boolean isStatic = fullMatch.contains("static ");
            boolean isFinal = fullMatch.contains("final ");
            boolean isTransient = fullMatch.contains("transient ");
            boolean isVolatile = fullMatch.contains("volatile ");
            
            fields.add(FieldInfo.builder()
                    .name(name)
                    .type(type)
                    .accessModifier(accessModifier)
                    .isStatic(isStatic)
                    .isFinal(isFinal)
                    .isTransient(isTransient)
                    .isVolatile(isVolatile)
                    .annotations(annotations)
                    .defaultValue(defaultValue)
                    .build());
        }
        
        return fields;
    }

    private List<MethodInfo> extractMethods(String content) {
        List<MethodInfo> methods = new ArrayList<>();
        Matcher matcher = METHOD_PATTERN.matcher(content);
        
        while (matcher.find()) {
            String accessModifier = matcher.group(1);
            String returnType = matcher.group(2).trim();
            String name = matcher.group(3).trim();
            String params = matcher.group(4);
            String exceptions = matcher.group(5);
            
            // Extract annotations
            int methodStart = matcher.start();
            String beforeMethod = content.substring(Math.max(0, methodStart - 300), methodStart);
            List<String> annotations = extractAnnotationsFromText(beforeMethod);
            
            // Extract JavaDoc
            String javaDoc = extractJavaDoc(beforeMethod);
            
            // Parse parameters
            List<MethodInfo.ParameterInfo> parameters = parseParameters(params);
            
            // Parse exceptions
            List<String> exceptionList = exceptions != null 
                    ? Arrays.asList(exceptions.split(",\\s*")) 
                    : Collections.emptyList();
            
            // Determine modifiers
            String fullMatch = matcher.group(0);
            boolean isStatic = fullMatch.contains("static ");
            boolean isFinal = fullMatch.contains("final ");
            boolean isAbstract = fullMatch.contains("abstract ") || name.equals(returnType);
            boolean isSynchronized = fullMatch.contains("synchronized ");
            
            // Extract method body (simplified)
            int bodyStart = content.indexOf('{', matcher.end());
            String body = null;
            if (bodyStart > 0) {
                int braceCount = 1;
                int i = bodyStart + 1;
                while (i < content.length() && braceCount > 0) {
                    if (content.charAt(i) == '{') braceCount++;
                    else if (content.charAt(i) == '}') braceCount--;
                    i++;
                }
                body = content.substring(bodyStart + 1, i - 1).trim();
            }
            
            methods.add(MethodInfo.builder()
                    .name(name)
                    .returnType(returnType)
                    .accessModifier(accessModifier)
                    .parameters(parameters)
                    .annotations(annotations)
                    .exceptions(exceptionList)
                    .javaDoc(javaDoc)
                    .isStatic(isStatic)
                    .isFinal(isFinal)
                    .isAbstract(isAbstract)
                    .isSynchronized(isSynchronized)
                    .body(body)
                    .build());
        }
        
        return methods;
    }

    private List<String> extractAnnotationsFromText(String text) {
        List<String> annotations = new ArrayList<>();
        Matcher annotationMatcher = ANNOTATION_PATTERN.matcher(text);
        while (annotationMatcher.find()) {
            annotations.add(annotationMatcher.group(1));
        }
        return annotations;
    }

    private String extractJavaDoc(String text) {
        Matcher matcher = JAVADOC_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1).trim()
                    .replaceAll("\\*\\s*", "")
                    .replaceAll("\\s+", " ")
                    .trim();
        }
        return null;
    }

    private List<MethodInfo.ParameterInfo> parseParameters(String params) {
        if (params == null || params.trim().isEmpty()) {
            return Collections.emptyList();
        }
        
        List<MethodInfo.ParameterInfo> parameters = new ArrayList<>();
        String[] paramArray = params.split(",");
        
        for (String param : paramArray) {
            param = param.trim();
            if (param.isEmpty()) continue;
            
            String[] parts = param.split("\\s+");
            if (parts.length >= 2) {
                String type = parts[0];
                String name = parts[parts.length - 1];
                parameters.add(MethodInfo.ParameterInfo.builder()
                        .type(type)
                        .name(name)
                        .build());
            }
        }
        
        return parameters;
    }

    private String extractAccessModifier(String text) {
        if (text.contains("public ")) return "public";
        if (text.contains("private ")) return "private";
        if (text.contains("protected ")) return "protected";
        return "package-private";
    }
}