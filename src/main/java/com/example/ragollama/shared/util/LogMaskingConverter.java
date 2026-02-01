package com.example.ragollama.shared.util;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LogMaskingConverter extends ClassicConverter {

    private static final Pattern SENSITIVE_DATA_PATTERN = Pattern.compile(
            "([\"']?(?:password|token|secret|apiKey)[\"']?\\s*[:=]\\s*[\"'])([^\"']*)([\"'])",
            Pattern.CASE_INSENSITIVE);

    @Override
    public String convert(ILoggingEvent event) {
        return mask(event.getFormattedMessage());
    }

    private String mask(String message) {
        if (message == null || message.isBlank()) {
            return message;
        }
        // Используем Matcher для поиска и замены всех вхождений
        Matcher matcher = SENSITIVE_DATA_PATTERN.matcher(message);
        // replaceAll заменяет найденное значение на комбинацию захваченных групп
        // $1 - префикс, $3 - суффикс. Между ними вставляется маска.
        return matcher.replaceAll("$1********$3");
    }
}
