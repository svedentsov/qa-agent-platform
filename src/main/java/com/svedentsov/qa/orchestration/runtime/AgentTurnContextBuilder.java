package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Собирает per-turn контекст агентского runtime из запроса, памяти, навыков, RAG/context references,
 * evidence freshness и project instruction boundary.
 *
 * <p>Builder является единой точкой, где чатовый запрос превращается в {@link AgentContext} для
 * циклом планировщика и выполнения. Новые поверхности агентской среды должны добавляться здесь явно, чтобы трасса,
 * prompt boundary и redaction оставались согласованными.</p>
 */
@Component
public class AgentTurnContextBuilder {

    public static final String ISOLATION_ENVELOPE_KEY = "agentRuntimeIsolation";
    public static final String CAPABILITY_PROFILE_KEY = "capabilityProfile";
    public static final String MEMORY_SNAPSHOT_KEY = "agentMemorySnapshot";
    public static final String SKILL_INDEX_KEY = "agentSkillIndex";
    public static final String CONTEXT_COMPRESSION_KEY = "agentContextCompression";
    public static final String PROMPT_BOUNDARY_POLICY_KEY = "agentPromptBoundaryPolicy";
    public static final String RUNTIME_BUDGET_KEY = "agentRuntimeBudget";
    public static final String CONTEXT_REFERENCES_KEY = "agentContextReferences";
    public static final String VERIFICATION_EVIDENCE_KEY = "agentVerificationEvidence";
    public static final String PROJECT_INSTRUCTION_BOUNDARY_KEY = "agentProjectInstructionBoundary";

    private final AgentWorkflowContextEnricher contextEnricher;
    private final AgentConversationMemoryService memoryService;
    private final AgentRuntimeSkillIndexService skillIndexService;
    private final AgentRuntimeContextCompressionService contextCompressionService;
    private final AgentRuntimePromptBoundaryPolicyService promptBoundaryPolicyService;
    private final AgentContextReferenceResolver contextReferenceResolver;
    private final AgentVerificationEvidenceFreshnessService evidenceFreshnessService;
    private final AgentProjectInstructionBoundaryService projectInstructionBoundaryService;
    private final AgentFollowUpContextResolver followUpContextResolver;

    @Autowired
    public AgentTurnContextBuilder(
            AgentWorkflowContextEnricher contextEnricher,
            AgentConversationMemoryService memoryService,
            AgentRuntimeSkillIndexService skillIndexService,
            AgentRuntimeContextCompressionService contextCompressionService,
            AgentRuntimePromptBoundaryPolicyService promptBoundaryPolicyService,
            AgentContextReferenceResolver contextReferenceResolver,
            AgentVerificationEvidenceFreshnessService evidenceFreshnessService,
            AgentProjectInstructionBoundaryService projectInstructionBoundaryService,
            AgentFollowUpContextResolver followUpContextResolver
    ) {
        this.contextEnricher = contextEnricher;
        this.memoryService = memoryService == null ? new AgentConversationMemoryService() : memoryService;
        this.skillIndexService = skillIndexService == null ? new AgentRuntimeSkillIndexService() : skillIndexService;
        this.contextCompressionService = contextCompressionService == null
                ? new AgentRuntimeContextCompressionService()
                : contextCompressionService;
        this.promptBoundaryPolicyService = promptBoundaryPolicyService == null
                ? new AgentRuntimePromptBoundaryPolicyService()
                : promptBoundaryPolicyService;
        this.contextReferenceResolver = contextReferenceResolver == null
                ? new AgentContextReferenceResolver()
                : contextReferenceResolver;
        this.evidenceFreshnessService = evidenceFreshnessService == null
                ? new AgentVerificationEvidenceFreshnessService()
                : evidenceFreshnessService;
        this.projectInstructionBoundaryService = projectInstructionBoundaryService == null
                ? new AgentProjectInstructionBoundaryService()
                : projectInstructionBoundaryService;
        this.followUpContextResolver = followUpContextResolver;
    }

    public AgentTurnContextBuilder(
            AgentWorkflowContextEnricher contextEnricher,
            AgentConversationMemoryService memoryService,
            AgentRuntimeSkillIndexService skillIndexService,
            AgentRuntimeContextCompressionService contextCompressionService,
            AgentRuntimePromptBoundaryPolicyService promptBoundaryPolicyService,
            AgentContextReferenceResolver contextReferenceResolver,
            AgentVerificationEvidenceFreshnessService evidenceFreshnessService,
            AgentProjectInstructionBoundaryService projectInstructionBoundaryService
    ) {
        this(
                contextEnricher,
                memoryService,
                skillIndexService,
                contextCompressionService,
                promptBoundaryPolicyService,
                contextReferenceResolver,
                evidenceFreshnessService,
                projectInstructionBoundaryService,
                null
        );
    }

    public AgentTurnContextBuilder(
            AgentWorkflowContextEnricher contextEnricher,
            AgentConversationMemoryService memoryService,
            AgentRuntimeSkillIndexService skillIndexService,
            AgentRuntimeContextCompressionService contextCompressionService,
            AgentRuntimePromptBoundaryPolicyService promptBoundaryPolicyService,
            AgentContextReferenceResolver contextReferenceResolver
    ) {
        this(
                contextEnricher,
                memoryService,
                skillIndexService,
                contextCompressionService,
                promptBoundaryPolicyService,
                contextReferenceResolver,
                new AgentVerificationEvidenceFreshnessService(),
                new AgentProjectInstructionBoundaryService()
        );
    }

    public AgentTurnContextBuilder(
            AgentWorkflowContextEnricher contextEnricher,
            AgentConversationMemoryService memoryService,
            AgentRuntimeSkillIndexService skillIndexService,
            AgentRuntimeContextCompressionService contextCompressionService,
            AgentRuntimePromptBoundaryPolicyService promptBoundaryPolicyService
    ) {
        this(
                contextEnricher,
                memoryService,
                skillIndexService,
                contextCompressionService,
                promptBoundaryPolicyService,
                new AgentContextReferenceResolver()
        );
    }

    public AgentTurnContextBuilder(
            AgentWorkflowContextEnricher contextEnricher,
            AgentConversationMemoryService memoryService,
            AgentRuntimeSkillIndexService skillIndexService,
            AgentRuntimeContextCompressionService contextCompressionService
    ) {
        this(
                contextEnricher,
                memoryService,
                skillIndexService,
                contextCompressionService,
                new AgentRuntimePromptBoundaryPolicyService()
        );
    }

    public AgentTurnContextBuilder(
            AgentWorkflowContextEnricher contextEnricher,
            AgentConversationMemoryService memoryService,
            AgentRuntimeSkillIndexService skillIndexService
    ) {
        this(contextEnricher, memoryService, skillIndexService, new AgentRuntimeContextCompressionService());
    }

    public AgentTurnContextBuilder(
            AgentWorkflowContextEnricher contextEnricher,
            AgentConversationMemoryService memoryService
    ) {
        this(contextEnricher, memoryService, new AgentRuntimeSkillIndexService());
    }

    public AgentTurnContextBuilder(AgentWorkflowContextEnricher contextEnricher) {
        this(contextEnricher, new AgentConversationMemoryService(), new AgentRuntimeSkillIndexService());
    }

    public Mono<AgentContext> build(UniversalRequest request) {
        return Mono.deferContextual(contextView -> {
            RequestIdentity identity = contextView.hasKey(RequestIdentity.CONTEXT_KEY)
                    ? contextView.get(RequestIdentity.CONTEXT_KEY)
                    : null;
            AgentRuntimeIsolationEnvelope envelope = AgentRuntimeIsolationEnvelope.from(request, identity);
            return resolveFollowUpContext(request)
                    .flatMap(effectiveRequest -> contextEnricher.enrich(effectiveRequest)
                            .map(context -> withRuntimeMetadata(context, envelope, effectiveRequest)));
        });
    }

    private Mono<UniversalRequest> resolveFollowUpContext(UniversalRequest request) {
        if (followUpContextResolver == null) {
            return Mono.just(request);
        }
        return followUpContextResolver.resolve(request);
    }

    private AgentContext withRuntimeMetadata(
            AgentContext context,
            AgentRuntimeIsolationEnvelope envelope,
            UniversalRequest request
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(context.payload());
        payload.put(ISOLATION_ENVELOPE_KEY, envelope);
        payload.put(CAPABILITY_PROFILE_KEY, envelope.capabilityProfile().name());
        payload.put(MEMORY_SNAPSHOT_KEY, memoryService.snapshot(request));
        payload.put(SKILL_INDEX_KEY, skillIndexService.index(request));
        payload.put(CONTEXT_COMPRESSION_KEY, contextCompressionService.compress(request));
        payload.put(PROMPT_BOUNDARY_POLICY_KEY, promptBoundaryPolicyService.build(request, envelope));
        payload.put(PROJECT_INSTRUCTION_BOUNDARY_KEY, projectInstructionBoundaryService.inspectDefaultWorkspace());
        AgentContext runtimeContext = new AgentContext(context.sessionId(), context.traceId(), payload);
        AgentContextReferences contextReferences = contextReferenceResolver.resolve(request, runtimeContext, envelope);
        payload.put(CONTEXT_REFERENCES_KEY, contextReferences);
        payload.put(VERIFICATION_EVIDENCE_KEY, evidenceFreshnessService.notRun(
                "agent-turn",
                subjectId(context, request),
                contextReferences
        ));
        return new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    private String subjectId(AgentContext context, UniversalRequest request) {
        if (context != null && context.sessionId() != null) {
            return context.sessionId().toString();
        }
        if (request != null && request.sessionId() != null) {
            return request.sessionId().toString();
        }
        return "anonymous-turn";
    }
}
