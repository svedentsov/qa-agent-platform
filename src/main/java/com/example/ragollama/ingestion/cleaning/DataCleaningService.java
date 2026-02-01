package com.example.ragollama.ingestion.cleaning;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class DataCleaningService {

    private final List<TextCleaner> cleaners;

    public String cleanDocumentText(String rawText) {
        String cleanedText = rawText;
        for (TextCleaner cleaner : cleaners) {
            cleanedText = cleaner.clean(cleanedText);
        }
        return cleanedText;
    }
}
