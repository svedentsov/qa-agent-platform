package com.example.ragollama.agent.accessibility.tools;

import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class AccessibilityScannerService {

    public List<AccessibilityViolation> scan(String htmlContent) {
        log.info("Запуск mock-сканера доступности...");
        if (htmlContent != null && htmlContent.contains("<img src=")) {
            if (!htmlContent.matches(".*<img[^>]+alt=.*")) {
                return List.of(
                        new AccessibilityViolation(
                                "image-alt",
                                "critical",
                                "Images must have alternate text",
                                "https://dequeuniversity.com/rules/axe/4.4/image-alt",
                                List.of("img[src=\"logo.png\"]")
                        ),
                        new AccessibilityViolation(
                                "color-contrast",
                                "serious",
                                "Elements must have sufficient color contrast",
                                "https://dequeuniversity.com/rules/axe/4.4/color-contrast",
                                List.of("button.primary")
                        )
                );
            }
        }
        return List.of();
    }
}
