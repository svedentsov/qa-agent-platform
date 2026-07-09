package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Извлекает безопасные ссылки на контекст из запроса, полезной нагрузки агентской среды,
 * результата доски задач и деталей трассы.
 *
 * <p>Resolver собирает только метаданные ссылок и делегирует область владельца, URI, решение безопасности
 * и построение хеша в {@link AgentContextReferenceFactory}. Сырой контент источников в результат
 * не переносится.</p>
 */
@Component
public class AgentContextReferenceResolver {

    private static final String UUID_REGEX =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>)\\]\"']+");
    private static final Pattern TMS_TEST_CASE_PATH = Pattern.compile(
            "(?i)(?:https?://[^\\s<>)\\]\"']+)?(?:/api/v1/tms/test-cases|/tms)/(" + UUID_REGEX + ")(?:/(?:edit|view))?"
    );

    private final AgentContextReferenceFactory referenceFactory = new AgentContextReferenceFactory();

    public AgentContextReferences resolve(
            UniversalRequest request,
            AgentContext context,
            AgentRuntimeIsolationEnvelope envelope
    ) {
        if (request == null && context == null) {
            return AgentContextReferences.empty();
        }

        List<AgentContextReference> references = new ArrayList<>();
        String ownerScope = referenceFactory.ownerScope(request, context, envelope);

        addSessionReference(references, request, context, ownerScope);
        addUuidReferences(references, AgentContextReferenceType.FILE, request == null ? null : request.fileIds(), ownerScope);
        addUuidReferences(references, AgentContextReferenceType.KNOWLEDGE_PAGE, request == null ? null : request.knowledgePageIds(), ownerScope);
        addOpenApiReference(references, request, ownerScope);
        addInlineContextReference(references, request, ownerScope);
        addRequestTextLinkReferences(references, request, ownerScope);
        addKnowledgeContextReferences(references, context, ownerScope);
        addContextPayloadReferences(references, context, ownerScope, "runtime-payload");

        return referenceFactory.references(references);
    }

    public AgentContextReferences resolveRuntimePayload(
            UUID sessionId,
            Map<String, Object> payload,
            String retrievalMethod
    ) {
        Map<String, Object> safePayload = payload == null ? Map.of() : new LinkedHashMap<>(payload);
        AgentContext context = new AgentContext(sessionId, "", safePayload);
        List<AgentContextReference> references = new ArrayList<>();
        String ownerScope = referenceFactory.ownerScope(null, context, null);
        addSessionReference(references, null, context, ownerScope);
        addMapPayloadReferences(references, safePayload, ownerScope, referenceFactory.fallback(retrievalMethod, "runtime-payload"));
        addExistingTraceReferences(references, safePayload.get(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY), ownerScope);
        return referenceFactory.references(references);
    }

    public AgentContextReferences resolveTaskBoardResult(
            UUID sessionId,
            UUID boardId,
            UUID taskId,
            String workerId,
            Map<String, Object> resultPayload
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (boardId != null) {
            payload.put("boardId", boardId.toString());
        }
        if (taskId != null) {
            payload.put("taskId", taskId.toString());
        }
        if (workerId != null && !workerId.isBlank()) {
            payload.put("workerId", workerId);
        }
        if (resultPayload != null) {
            for (AgentContextPayloadReferenceKey key : AgentContextPayloadReferenceKey.taskBoardResultHandleKeys()) {
                copyHandle(payload, resultPayload, key.payloadKey());
            }
        }
        return resolveRuntimePayload(sessionId, payload, "task-board-result-reentry");
    }

    public AgentContextReferences resolveTraceReferences(
            UUID sessionId,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        Map<String, Object> seedPayload = new LinkedHashMap<>();
        if (taskId != null) {
            seedPayload.put("taskId", taskId.toString());
        }
        AgentContext context = new AgentContext(sessionId, "", seedPayload);
        String ownerScope = referenceFactory.ownerScope(null, context, null);
        List<AgentContextReference> references = new ArrayList<>();
        addSessionReference(references, null, context, ownerScope);
        addMapPayloadReferences(references, seedPayload, ownerScope, "trajectory-replay");
        if (trace != null) {
            for (Map<String, Object> event : trace) {
                AgentContextReferencePayloadView detailsView = AgentContextReferencePayloadView.from(event == null ? null : event.get("details"));
                Map<String, Object> details = detailsView.values();
                addMapPayloadReferences(references, details, ownerScope, "trajectory-trace-details");
                addExistingTraceReferences(references, detailsView.value(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY), ownerScope);
                addExistingTraceReferences(references, detailsView.value("contextReferences"), ownerScope);
            }
        }
        return referenceFactory.references(references);
    }

    private void addContextPayloadReferences(
            List<AgentContextReference> references,
            AgentContext context,
            String ownerScope,
            String retrievalMethod
    ) {
        if (context == null || context.payload() == null) {
            return;
        }
        addMapPayloadReferences(references, context.payload(), ownerScope, retrievalMethod);
    }

    private void addMapPayloadReferences(
            List<AgentContextReference> references,
            Map<String, Object> payload,
            String ownerScope,
            String retrievalMethod
    ) {
        if (payload == null || payload.isEmpty()) {
            return;
        }
        for (AgentContextPayloadReferenceKey key : AgentContextPayloadReferenceKey.values()) {
            addPayloadReference(references, payload, key, ownerScope, retrievalMethod);
        }
    }

    private void addSessionReference(
            List<AgentContextReference> references,
            UniversalRequest request,
            AgentContext context,
            String ownerScope
    ) {
        UUID sessionId = request == null ? null : request.sessionId();
        if (sessionId == null && context != null) {
            sessionId = context.sessionId();
        }
        if (sessionId == null) {
            return;
        }
        references.add(referenceFactory.reference(
                AgentContextReferenceType.SESSION,
                sessionId.toString(),
                "session:" + sessionId,
                ownerScope,
                "request-session",
                AgentContextReferenceFactory.SECURITY_ALLOWED_REFERENCE_ONLY,
                AgentContextReferenceMetadata.sessionScoped().toMap()
        ));
    }

    private void addUuidReferences(
            List<AgentContextReference> references,
            AgentContextReferenceType type,
            List<UUID> ids,
            String ownerScope
    ) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        ids.stream()
                .filter(id -> id != null)
                .distinct()
                .forEach(id -> references.add(referenceFactory.reference(
                        type,
                        id.toString(),
                        referenceFactory.sourceUri(type, id.toString()),
                        ownerScope,
                        "explicit-request-id",
                        AgentContextReferenceFactory.SECURITY_ALLOWED_EXPLICIT_ID,
                        AgentContextReferenceMetadata.explicitRequestId().toMap()
                )));
    }

    private void addOpenApiReference(
            List<AgentContextReference> references,
            UniversalRequest request,
            String ownerScope
    ) {
        if (request == null || request.openApiSource() == null) {
            return;
        }
        if (request.openApiSource() instanceof OpenApiSourceRequest.ByUrl byUrl) {
            String value = referenceFactory.safeText(byUrl.value());
            if (!value.isBlank()) {
                references.add(referenceFactory.reference(
                        AgentContextReferenceType.URL,
                        referenceFactory.sha256("url:" + value).substring(0, 16),
                        value,
                        ownerScope,
                        "openapi-url",
                        AgentContextReferenceFactory.SECURITY_ALLOWED_REFERENCE_ONLY,
                        AgentContextReferenceMetadata.openApiSource().toMap()
                ));
            }
            return;
        }
        if (request.openApiSource() instanceof OpenApiSourceRequest.ByContent byContent) {
            String value = referenceFactory.safeText(byContent.value());
            if (!value.isBlank()) {
                references.add(referenceFactory.reference(
                        AgentContextReferenceType.INLINE_CONTEXT,
                        referenceFactory.sha256("openapi-content:" + value).substring(0, 16),
                        "inline:openapi-content",
                        ownerScope,
                        "openapi-inline-content",
                        AgentContextReferenceFactory.SECURITY_ALLOWED_INLINE_HASH_ONLY,
                        AgentContextReferenceMetadata.openApiInlineContent().toMap()
                ));
            }
        }
    }

    private void addInlineContextReference(
            List<AgentContextReference> references,
            UniversalRequest request,
            String ownerScope
    ) {
        if (request == null || request.context() == null || request.context().isBlank()) {
            return;
        }
        String context = referenceFactory.safeText(request.context());
        references.add(referenceFactory.reference(
                AgentContextReferenceType.INLINE_CONTEXT,
                referenceFactory.sha256("inline-context:" + context).substring(0, 16),
                "inline:user-context",
                ownerScope,
                "explicit-inline-context",
                AgentContextReferenceFactory.SECURITY_ALLOWED_INLINE_HASH_ONLY,
                AgentContextReferenceMetadata.inlineContext(context.length()).toMap()
        ));
    }

    private void addRequestTextLinkReferences(
            List<AgentContextReference> references,
            UniversalRequest request,
            String ownerScope
    ) {
        if (request == null) {
            return;
        }
        addRequestTextLinkReferences(references, request.query(), ownerScope, "query");
        addRequestTextLinkReferences(references, request.context(), ownerScope, "context");
    }

    private void addRequestTextLinkReferences(
            List<AgentContextReference> references,
            String value,
            String ownerScope,
            String sourceField
    ) {
        if (value == null || value.isBlank()) {
            return;
        }
        Matcher tmsMatcher = TMS_TEST_CASE_PATH.matcher(value);
        while (tmsMatcher.find()) {
            addTmsTestCaseReference(references, tmsMatcher.group(1), ownerScope, sourceField);
        }
        Matcher urlMatcher = URL_PATTERN.matcher(value);
        while (urlMatcher.find()) {
            String url = trimUrl(urlMatcher.group());
            if (tmsTestCaseId(url) != null) {
                continue;
            }
            references.add(referenceFactory.reference(
                    AgentContextReferenceType.URL,
                    url,
                    url,
                    ownerScope,
                    "request-text-link",
                    AgentContextReferenceFactory.SECURITY_ALLOWED_REFERENCE_ONLY,
                    AgentContextReferenceMetadata.requestTextLink(sourceField, "url").toMap()
            ));
        }
    }

    private void addTmsTestCaseReference(
            List<AgentContextReference> references,
            String testCaseId,
            String ownerScope,
            String sourceField
    ) {
        if (testCaseId == null || testCaseId.isBlank()) {
            return;
        }
        references.add(referenceFactory.reference(
                AgentContextReferenceType.TMS_TEST_CASE,
                testCaseId,
                referenceFactory.sourceUri(AgentContextReferenceType.TMS_TEST_CASE, testCaseId),
                ownerScope,
                "request-text-link",
                AgentContextReferenceFactory.SECURITY_ALLOWED_REFERENCE_ONLY,
                AgentContextReferenceMetadata.requestTextLink(sourceField, "tms_test_case").toMap()
        ));
    }

    private String tmsTestCaseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Matcher matcher = TMS_TEST_CASE_PATH.matcher(value);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String trimUrl(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.replaceAll("[.,;:!?]+$", "");
    }

    private void addKnowledgeContextReferences(
            List<AgentContextReference> references,
            AgentContext context,
            String ownerScope
    ) {
        Object knowledgeContext = context == null || context.payload() == null
                ? null
                : context.payload().get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
        if (!(knowledgeContext instanceof Map<?, ?> knowledgeMap)) {
            return;
        }
        Object sources = knowledgeMap.get("sources");
        if (!(sources instanceof List<?> sourceList)) {
            return;
        }
        for (Object sourceObject : sourceList) {
            if (!(sourceObject instanceof Map<?, ?> rawSource)) {
                continue;
            }
            AgentContextReferencePayloadView source = AgentContextReferencePayloadView.from(rawSource);
            AgentContextReferenceType type = sourceType(source);
            String sourceId = source.firstText("fileId", "pageId", "chunkId", "source");
            if (sourceId == null || sourceId.isBlank()) {
                continue;
            }
            String sourceUri = referenceFactory.sourceUri(type, sourceId);
            String securityDecision = referenceFactory.securityDecision(type, sourceUri, sourceId);
            references.add(referenceFactory.reference(
                    type,
                    sourceId,
                    sourceUri,
                    ownerScope,
                    "explicit-context-enricher",
                    securityDecision,
                    AgentContextReferenceMetadata.knowledgeSource(
                            source.value("ordinal"),
                            source.value("docType"),
                            source.value("chunkId")
                    ).toMap()
            ));
        }
    }

    private void addPayloadReference(
            List<AgentContextReference> references,
            AgentContext context,
            String payloadKey,
            AgentContextReferenceType type,
            String ownerScope
    ) {
        if (context == null || context.payload() == null) {
            return;
        }
        addPayloadReference(references, context.payload(), payloadKey, type, ownerScope, "runtime-payload");
    }

    private void addPayloadReference(
            List<AgentContextReference> references,
            Map<String, Object> payload,
            AgentContextPayloadReferenceKey payloadKey,
            String ownerScope,
            String retrievalMethod
    ) {
        addPayloadReference(
                references,
                payload,
                payloadKey.payloadKey(),
                payloadKey.referenceType(),
                ownerScope,
                retrievalMethod
        );
    }

    private void addPayloadReference(
            List<AgentContextReference> references,
            Map<String, Object> payload,
            String payloadKey,
            AgentContextReferenceType type,
            String ownerScope,
            String retrievalMethod
    ) {
        if (payload == null) {
            return;
        }
        Object value = payload.get(payloadKey);
        String sourceId = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (sourceId == null || sourceId.isBlank()) {
            return;
        }
        sourceId = sourceId.trim();
        references.add(referenceFactory.reference(
                type,
                sourceId,
                referenceFactory.sourceUri(type, sourceId),
                ownerScope,
                retrievalMethod,
                AgentContextReferenceFactory.SECURITY_ALLOWED_REFERENCE_ONLY,
                AgentContextReferenceMetadata.payloadKey(payloadKey).toMap()
        ));
    }

    private void addExistingTraceReferences(
            List<AgentContextReference> references,
            Object value,
            String ownerScope
    ) {
        AgentContextReferencePayloadView referenceSet = AgentContextReferencePayloadView.from(value);
        Object rawReferences = referenceSet.value("references");
        if (!(rawReferences instanceof Collection<?> items)) {
            return;
        }
        for (Object item : items) {
            AgentContextReferencePayloadView raw = AgentContextReferencePayloadView.from(item);
            if (raw.isEmpty()) {
                continue;
            }
            String sourceId = raw.firstText("sourceId", "referenceId", "sourceUri");
            if (sourceId == null || sourceId.isBlank()) {
                continue;
            }
            AgentContextReferenceType type = referenceFactory.referenceType(referenceFactory.stringValue(raw.value("type")));
            String referenceId = referenceFactory.fallback(referenceFactory.stringValue(raw.value("referenceId")),
                    "ctxref-" + referenceFactory.sha256("trace-reference:" + sourceId).substring(0, 16));
            String sourceUri = referenceFactory.fallback(referenceFactory.stringValue(raw.value("sourceUri")), referenceFactory.sourceUri(type, sourceId));
            String contentHash = referenceFactory.fallback(referenceFactory.stringValue(raw.value("contentHash")), referenceFactory.sha256(type.name() + "|" + sourceId + "|" + sourceUri));
            String version = referenceFactory.fallback(referenceFactory.stringValue(raw.value("version")), "sha256:" + referenceFactory.sha256(sourceId + "|" + sourceUri).substring(0, 16));
            String retrievalMethod = referenceFactory.fallback(referenceFactory.stringValue(raw.value("retrievalMethod")), "trajectory-trace-reference");
            String securityDecision = referenceFactory.fallback(referenceFactory.stringValue(raw.value("securityDecision")), AgentContextReferenceFactory.SECURITY_ALLOWED_REFERENCE_ONLY);
            references.add(new AgentContextReference(
                    referenceId,
                    type,
                    referenceFactory.fallback(referenceFactory.stringValue(raw.value("ownerScope")), ownerScope),
                    sourceId,
                    sourceUri,
                    contentHash,
                    version,
                    retrievalMethod,
                    securityDecision,
                    raw.mapValue("metadata")
            ));
        }
    }

    private void copyHandle(Map<String, Object> target, Map<String, Object> source, String key) {
        Object value = source.get(key);
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (text != null && !text.isBlank()) {
            target.put(key, value);
        }
    }

    private AgentContextReferenceType sourceType(AgentContextReferencePayloadView source) {
        String docType = source.firstText("docType");
        if (docType != null && docType.toLowerCase(Locale.ROOT).contains("knowledge")) {
            return AgentContextReferenceType.KNOWLEDGE_PAGE;
        }
        if (source.firstText("pageId") != null) {
            return AgentContextReferenceType.KNOWLEDGE_PAGE;
        }
        if (source.firstText("fileId") != null) {
            return AgentContextReferenceType.FILE;
        }
        String rawSource = source.firstText("source");
        if (rawSource != null && (rawSource.startsWith("http://") || rawSource.startsWith("https://"))) {
            return AgentContextReferenceType.URL;
        }
        return AgentContextReferenceType.FILE;
    }

}
