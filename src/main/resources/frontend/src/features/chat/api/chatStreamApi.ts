import type {
    ChatAgentMention,
    ChatInteractionMode,
    Message,
    PromptUsage,
    UniversalStreamResponse,
} from '../types/chatTypes';

type BuildIdentityHeaders = (endpoint: string) => Record<string, string>;
type ProcessSSEResponse = (response: Response) => AsyncGenerator<UniversalStreamResponse, void, undefined>;

interface ChatStreamDependencies {
    apiBaseUrl: string;
    buildIdentityHeaders: BuildIdentityHeaders;
    processSSEResponse: ProcessSSEResponse;
}

export const createChatStreamResponse = ({
    apiBaseUrl,
    buildIdentityHeaders,
    processSSEResponse,
}: ChatStreamDependencies) => async function* streamChatResponse(
    query: string,
    sessionId: string,
    signal: AbortSignal,
    history: Message[],
    fileIds?: string[],
    knowledgePageIds?: string[],
    parentMessageId?: string,
    promptUsages?: PromptUsage[],
    modelName?: string,
    mode?: ChatInteractionMode,
    agentMentions?: ChatAgentMention[]
): AsyncGenerator<UniversalStreamResponse, void, undefined> {
    const historyDto = history
        .filter(m => m.text && m.text.trim().length > 0)
        .map(m => ({type: m.type.toUpperCase(), content: m.text}));

    const endpoint = '/orchestrator/ask-stream';
    const identityHeaders = buildIdentityHeaders(endpoint);
    const body = {
        query,
        sessionId,
        history: historyDto,
        fileIds,
        knowledgePageIds,
        parentMessageId,
        promptUsages,
        modelName: modelName || undefined,
        mode: mode || undefined,
        agentMentions: agentMentions && agentMentions.length > 0 ? agentMentions : undefined
    };

    const response = await fetch(`${apiBaseUrl}${endpoint}`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
            'Accept': 'text/event-stream',
            ...identityHeaders,
        },
        body: JSON.stringify(body),
        signal,
    });
    yield* processSSEResponse(response);
};
