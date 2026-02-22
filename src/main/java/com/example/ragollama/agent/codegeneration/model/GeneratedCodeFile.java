package com.example.ragollama.agent.codegeneration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Модель сгенерированного файла.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeneratedCodeFile {
    
    private String fileName;
    private String filePath;
    private String content;
    private String language;
    private String fileType;
    private long sizeBytes;
    private Map<String, Object> metadata;
    private List<String> dependencies;
    private boolean isValid;
    private List<String> validationErrors;
}