package com.example.ragollama.tms.application.service;

import com.example.ragollama.shared.config.properties.JiraProperties;
import com.example.ragollama.tms.api.dto.JiraSyncRequest;
import com.example.ragollama.tms.api.dto.JiraSyncResponse;
import com.example.ragollama.tms.domain.integration.entity.JiraSyncRecord;
import com.example.ragollama.tms.domain.integration.repository.JiraSyncRecordRepository;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class JiraIntegrationService {

    private final JiraProperties jiraProperties;
    private final TestCaseRepository testCaseRepository;
    private final JiraSyncRecordRepository syncRecordRepository;
    private final ObjectMapper objectMapper;

    private WebClient getWebClient() {
        String auth = jiraProperties.apiUser() + ":" + jiraProperties.apiToken();
        String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
        return WebClient.builder()
                .baseUrl(jiraProperties.getApiUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + encodedAuth)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    public Mono<JiraSyncResponse> syncToJira(JiraSyncRequest request, String syncedBy) {
        return Mono.empty();
    }

    private TestCase createTestCaseFromJira(JsonNode fields, UUID projectId) {
        return TestCase.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .title(fields.get("summary").asText())
                .description(extractDescription(fields))
                .type(TestType.POSITIVE)
                .priority(Priority.MEDIUM)
                .status(TestCaseStatus.DRAFT)
                .preconditions("")
                .stepsJson(Json.of("[]"))
                .expectedResult("")
                .automated(false)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    private void updateTestCaseFromJira(TestCase testCase, JsonNode fields) {
        testCase.setTitle(fields.get("summary").asText());
        testCase.setDescription(extractDescription(fields));
        testCase.setUpdatedAt(OffsetDateTime.now());
    }

    private Mono<JiraSyncRecord> createSyncRecord(TestCase testCase, String projectKey, String issueKey) {
        JiraSyncRecord record = JiraSyncRecord.builder()
                .id(UUID.randomUUID())
                .testCaseId(testCase.getId())
                .jiraIssueKey(issueKey)
                .jiraIssueId(issueKey)
                .projectKey(projectKey)
                .lastSyncStatus(JiraSyncRecord.SyncStatus.SYNCED)
                .lastSyncTime(OffsetDateTime.now())
                .lastSyncMessage("Синхронизировано успешно")
                .localModifiedAt(testCase.getUpdatedAt())
                .remoteModifiedAt(OffsetDateTime.now())
                .build();

        return syncRecordRepository.save(record);
    }

    private String extractDescription(JsonNode fields) {
        return fields.has("description") ? fields.get("description").asText() : "";
    }

    public Mono<JiraSyncResponse> syncFromJira(JiraSyncRequest request, String syncedBy) {
        return Mono.empty();
    }

    public Mono<Boolean> testConnection() {
        return Mono.just(false);
    }

    public Flux<JsonNode> getProjects() {
        return Flux.empty();
    }

    public Mono<JsonNode> getIssue(String key) {
        return Mono.empty();
    }
}
