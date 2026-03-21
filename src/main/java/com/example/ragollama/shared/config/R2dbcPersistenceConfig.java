package com.example.ragollama.shared.config;

import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.ConnectionFactory;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;
import org.springframework.data.r2dbc.config.EnableR2dbcAuditing;
import org.springframework.data.r2dbc.convert.R2dbcCustomConversions;
import org.springframework.data.r2dbc.dialect.PostgresDialect;
import org.springframework.data.r2dbc.repository.config.EnableR2dbcRepositories;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Configuration
@EnableR2dbcRepositories(basePackages = {
        "com.example.ragollama.chat.domain",
        "com.example.ragollama.ingestion.domain",
        "com.example.ragollama.monitoring.domain",
        "com.example.ragollama.agent.metrics.domain",
        "com.example.ragollama.agent.dynamic",
        "com.example.ragollama.agent.finops.domain",
        "com.example.ragollama.agent.history",
        "com.example.ragollama.agent.orchestration.repository",
        "com.example.ragollama.agent.pipelines.core.repository",
        "com.example.ragollama.evaluation.domain",
        "com.example.ragollama.shared.task",
        "com.example.ragollama.web",
        "com.example.ragollama.consciousness",
        "com.example.ragollama.indexing",
        "com.example.ragollama.shared.prompts.domain",
        "com.example.ragollama.rag.cache",
        "com.example.ragollama.shared.config.domain",
        "com.example.ragollama.integrations.domain",
        "com.example.ragollama.knowledge.domain",
        "com.example.ragollama.knowledge.repository",
        "com.example.ragollama.knowledge.traceability",
        "com.example.ragollama.tms.domain",
        "com.example.ragollama.tms.agent.domain.repository"})
@EnableR2dbcAuditing(dateTimeProviderRef = "offsetDateTimeProvider")
@EnableTransactionManagement
@RequiredArgsConstructor
public class R2dbcPersistenceConfig {

    private final ObjectMapper objectMapper;

    @Bean
    @Primary
    public ReactiveTransactionManager r2dbcTransactionManager(ConnectionFactory connectionFactory) {
        return new R2dbcTransactionManager(connectionFactory);
    }

    @Bean(name = "offsetDateTimeProvider")
    public DateTimeProvider dateTimeProvider() {
        return () -> Optional.of(OffsetDateTime.now());
    }

    @Bean
    public R2dbcCustomConversions r2dbcCustomConversions() {
        List<Converter<?, ?>> converters = List.of(
                new MapToJsonConverter(objectMapper),
                new JsonToMapConverter(objectMapper),
                new MapStringDoubleToJsonConverter(objectMapper),
                new JsonToMapStringDoubleConverter(objectMapper),
                new ListSourceCitationToJsonConverter(objectMapper),
                new JsonToListSourceCitationConverter(objectMapper),
                new ListQueryFormationStepToJsonConverter(objectMapper),
                new JsonToListQueryFormationStepConverter(objectMapper),
                new ListAgentResultToJsonConverter(objectMapper),
                new JsonToListAgentResultConverter(objectMapper),
                new ListComputableGraphNodeToJsonConverter(objectMapper),
                new JsonToListComputableGraphNodeConverter(objectMapper),
                new ListAttachmentsToJsonConverter(objectMapper),
                new JsonToListAttachmentsConverter(objectMapper),
                // Конвертеры для String[] <-> text[] (PostgreSQL array)
                new StringArrayWritingConverter(),
                new StringArrayReadingConverter()
        );
        return R2dbcCustomConversions.of(PostgresDialect.INSTANCE, converters);
    }

    @WritingConverter
    @RequiredArgsConstructor
    private static class MapToJsonConverter implements Converter<Map<String, Object>, Json> {
        private final ObjectMapper objectMapper;

        @Override
        public Json convert(@NonNull Map<String, Object> source) {
            try {
                return source.isEmpty() ? Json.of("{}") : Json.of(objectMapper.writeValueAsBytes(source));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Serialization error", e);
            }
        }
    }

    @ReadingConverter
    @RequiredArgsConstructor
    private static class JsonToMapConverter implements Converter<Json, Map<String, Object>> {
        private final ObjectMapper objectMapper;

        @Override
        public Map<String, Object> convert(@NonNull Json source) {
            try {
                String jsonString = source.asString();
                if (jsonString == null || jsonString.isBlank() || "null".equalsIgnoreCase(jsonString.trim()))
                    return Collections.emptyMap();
                return objectMapper.readValue(jsonString, new TypeReference<>() {
                });
            } catch (IOException e) {
                return Collections.emptyMap();
            }
        }
    }

    @WritingConverter
    @RequiredArgsConstructor
    private static class ListAttachmentsToJsonConverter implements Converter<List<Map<String, String>>, Json> {
        private final ObjectMapper objectMapper;

        @Override
        public Json convert(@NonNull List<Map<String, String>> source) {
            try {
                return Json.of(objectMapper.writeValueAsBytes(source));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Serialization error", e);
            }
        }
    }

    @ReadingConverter
    @RequiredArgsConstructor
    private static class JsonToListAttachmentsConverter implements Converter<Json, List<Map<String, String>>> {
        private final ObjectMapper objectMapper;

        @Override
        public List<Map<String, String>> convert(@NonNull Json source) {
            try {
                String jsonString = source.asString();
                if (jsonString == null || jsonString.isBlank() || "[]".equals(jsonString))
                    return Collections.emptyList();
                return objectMapper.readValue(jsonString, new TypeReference<>() {
                });
            } catch (IOException e) {
                return Collections.emptyList();
            }
        }
    }

    @WritingConverter
    @RequiredArgsConstructor
    private static class MapStringDoubleToJsonConverter implements Converter<Map<String, Double>, Json> {
        private final ObjectMapper objectMapper;

        @Override
        public Json convert(@NonNull Map<String, Double> source) {
            try {
                return Json.of(objectMapper.writeValueAsBytes(source));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Serialization error", e);
            }
        }
    }

    @ReadingConverter
    @RequiredArgsConstructor
    private static class JsonToMapStringDoubleConverter implements Converter<Json, Map<String, Double>> {
        private final ObjectMapper objectMapper;

        @Override
        public Map<String, Double> convert(@NonNull Json source) {
            try {
                return objectMapper.readValue(source.asString(), new TypeReference<>() {
                });
            } catch (IOException e) {
                return Collections.emptyMap();
            }
        }
    }

    @WritingConverter
    @RequiredArgsConstructor
    private static class ListSourceCitationToJsonConverter implements Converter<List<SourceCitation>, Json> {
        private final ObjectMapper objectMapper;

        @Override
        public Json convert(@NonNull List<SourceCitation> source) {
            try {
                return Json.of(objectMapper.writeValueAsBytes(source));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Serialization error", e);
            }
        }
    }

    @ReadingConverter
    @RequiredArgsConstructor
    private static class JsonToListSourceCitationConverter implements Converter<Json, List<SourceCitation>> {
        private final ObjectMapper objectMapper;

        @Override
        public List<SourceCitation> convert(@NonNull Json source) {
            try {
                return objectMapper.readValue(source.asString(), new TypeReference<>() {
                });
            } catch (IOException e) {
                return Collections.emptyList();
            }
        }
    }

    @WritingConverter
    @RequiredArgsConstructor
    private static class ListQueryFormationStepToJsonConverter implements Converter<List<QueryFormationStep>, Json> {
        private final ObjectMapper objectMapper;

        @Override
        public Json convert(@NonNull List<QueryFormationStep> source) {
            try {
                return Json.of(objectMapper.writeValueAsBytes(source));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Serialization error", e);
            }
        }
    }

    @ReadingConverter
    @RequiredArgsConstructor
    private static class JsonToListQueryFormationStepConverter implements Converter<Json, List<QueryFormationStep>> {
        private final ObjectMapper objectMapper;

        @Override
        public List<QueryFormationStep> convert(@NonNull Json source) {
            try {
                return objectMapper.readValue(source.asString(), new TypeReference<>() {
                });
            } catch (IOException e) {
                return Collections.emptyList();
            }
        }
    }

    @WritingConverter
    @RequiredArgsConstructor
    private static class ListAgentResultToJsonConverter implements Converter<List<AgentResult>, Json> {
        private final ObjectMapper objectMapper;

        @Override
        public Json convert(@NonNull List<AgentResult> source) {
            try {
                return Json.of(objectMapper.writeValueAsBytes(source));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Serialization error", e);
            }
        }
    }

    @ReadingConverter
    @RequiredArgsConstructor
    private static class JsonToListAgentResultConverter implements Converter<Json, List<AgentResult>> {
        private final ObjectMapper objectMapper;

        @Override
        public List<AgentResult> convert(@NonNull Json source) {
            try {
                String jsonString = source.asString();
                if (jsonString == null || jsonString.isBlank() || "null".equalsIgnoreCase(jsonString.trim()))
                    return Collections.emptyList();
                return objectMapper.readValue(jsonString, new TypeReference<>() {
                });
            } catch (IOException e) {
                return Collections.emptyList();
            }
        }
    }

    @WritingConverter
    @RequiredArgsConstructor
    private static class ListComputableGraphNodeToJsonConverter implements Converter<List<ComputableGraph.Node>, Json> {
        private final ObjectMapper objectMapper;

        @Override
        public Json convert(@NonNull List<ComputableGraph.Node> source) {
            try {
                return Json.of(objectMapper.writeValueAsBytes(source));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Serialization error", e);
            }
        }
    }

    @ReadingConverter
    @RequiredArgsConstructor
    private static class JsonToListComputableGraphNodeConverter implements Converter<Json, List<ComputableGraph.Node>> {
        private final ObjectMapper objectMapper;

        @Override
        public List<ComputableGraph.Node> convert(@NonNull Json source) {
            try {
                String jsonString = source.asString();
                if (jsonString == null || jsonString.isBlank() || "null".equalsIgnoreCase(jsonString.trim()))
                    return Collections.emptyList();
                return objectMapper.readValue(jsonString, new TypeReference<>() {
                });
            } catch (IOException e) {
                return Collections.emptyList();
            }
        }
    }

    /**
     * Конвертер для записи String[] в PostgreSQL text[].
     */
    @WritingConverter
    private static class StringArrayWritingConverter implements Converter<String[], Object> {
        @Override
        public Object convert(@NonNull String[] source) {
            // Возвращаем массив как есть - r2dbc-postgres умеет работать с массивами нативно
            return source;
        }
    }

    /**
     * Конвертер для чтения PostgreSQL text[] в String[].
     */
    @ReadingConverter
    private static class StringArrayReadingConverter implements Converter<Object, String[]> {
        @Override
        public String[] convert(@NonNull Object source) {
            if (source instanceof String[] strings) {
                return strings;
            }
            if (source instanceof String str) {
                // Если пришла строка, парсим как массив PostgreSQL
                if (str.isBlank() || "null".equalsIgnoreCase(str.trim())) {
                    return new String[0];
                }
                // Парсинг PostgreSQL array формата {elem1,elem2}
                if (str.startsWith("{") && str.endsWith("}")) {
                    String content = str.substring(1, str.length() - 1);
                    if (content.isEmpty()) {
                        return new String[0];
                    }
                    return content.split(",");
                }
            }
            return new String[0];
        }
    }
}
