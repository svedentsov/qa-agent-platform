package com.example.ragollama.agent.filesystem.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * Результат операции с файловой системой.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileSystemResult {
    
    private String operation;
    private String path;
    private boolean success;
    private String message;
    private boolean exists;
    private boolean isDirectory;
    private long size;
    private String content;
    private List<String> children;
    private Instant lastModified;
    private String mimeType;
}