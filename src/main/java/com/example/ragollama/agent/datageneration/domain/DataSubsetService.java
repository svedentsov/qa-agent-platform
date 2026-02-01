package com.example.ragollama.agent.datageneration.domain;

import com.example.ragollama.shared.processing.PiiRedactionService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DataSubsetService {

    private final JdbcTemplate jdbcTemplate;
    private final PiiRedactionService piiRedactionService;
    private final ObjectMapper objectMapper;

    public List<Map<String, Object>> executeAndMask(String sqlQuery) {
        log.warn("Выполнение потенциально небезопасного, сгенерированного AI SQL-запроса: {}", sqlQuery);
        List<Map<String, Object>> rawData = jdbcTemplate.queryForList(sqlQuery);

        return rawData.stream()
                .map(this::maskRow)
                .collect(Collectors.toList());
    }

    private Map<String, Object> maskRow(Map<String, Object> row) {
        return row.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> maskValue(entry.getValue())
                ));
    }

    private Object maskValue(Object value) {
        if (value instanceof String stringValue) {
            try {
                String jsonString = objectMapper.writeValueAsString(stringValue);
                return piiRedactionService.redact(jsonString);
            } catch (JsonProcessingException e) {
                return piiRedactionService.redact(stringValue);
            }
        }
        return value;
    }
}
