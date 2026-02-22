package com.example.ragollama.agent.selfmodification.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Результат модификации файла.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModificationResult {
    
    private String filePath;
    private String operation;
    private String backupPath;
    private int linesAdded;
    private int linesRemoved;
    private int linesModified;
    private String checksum;
    private Instant timestamp;
    private boolean success;
    private String errorMessage;
}