import type {
    AssistantStreamEventMetadata,
    ChatAgentMention,
    ChatInteractionMode,
    Message,
    PromptUsage,
    UniversalStreamResponse,
} from '../types/chatTypes';
import {
    assistantStreamEventMetadata,
    AssistantStreamProtocolError,
} from './assistantStreamProtocol';
import { CHAT_HISTORY_CONTEXT_LIMIT } from '../hooks/chatInputTypes';

type BuildIdentityHeaders = (endpoint: string) => Record<string, string>;
type ProcessSSEResponse = (
    response: Response,
) => AsyncGenerator<UniversalStreamResponse, void, undefined>;

interface ChatStreamDependencies {
    apiBaseUrl: string;
    buildIdentityHeaders: BuildIdentityHeaders;
    processSSEResponse: ProcessSSEResponse;
}

export interface AssistantStreamResumeOptions {
    lastAppliedEventId?: string | null;
    lastAppliedSequence?: number | null;
    expectedCorrelationId?: string | null;
    onEventApplied?: (metadata: AssistantStreamEventMetadata) => void;
}

export class AssistantStreamCursorExpiredError extends Error {
    readonly code = 'ASSISTANT_STREAM_CURSOR_EXPIRED';
    readonly canonicalRefetchRequired = true;

    constructor(
        readonly sessionId: string,
        readonly clientTurnId: string,
        readonly lastAppliedEventId: string,
    ) {
        super('Assistant stream cursor expired; canonical conversation state must be reloaded.');
        this.name = 'AssistantStreamCursorExpiredError';
    }
}

const comparableIdentity = (value: string | null | undefined): string | null => (
    value?.trim().toLowerCase() || null
);

const retryable = (error: unknown): boolean => {
    if (error instanceof AssistantStreamProtocolError) return true;
    if (error instanceof TypeError) return true;
    if (error && typeof error === 'object' && 'status' in error) {
        const status = Number((error as {status?: unknown}).status);
        return status === 408 || status === 429 || status >= 500;
    }
    return error instanceof Error && error.message === 'Assistant event stream ended before a terminal event';
};

const waitBeforeRetry = (attempt: number, signal: AbortSignal): Promise<void> => new Promise((resolve, reject) => {
    const onAbort = () => {
        clearTimeout(timeout);
        reject(new DOMException('Assistant stream was aborted.', 'AbortError'));
    };
    const timeout = setTimeout(() => {
        signal.removeEventListener('abort', onAbort);
        resolve();
    }, Math.min(100 * (2 ** Math.max(0, attempt - 1)), 500));
    if (signal.aborted) {
        onAbort();
        return;
    }
    signal.addEventListener('abort', onAbort, {once: true});
});

export const createChatStreamResponse = ({
    apiBaseUrl,
    buildIdentityHeaders,
    processSSEResponse,
}: ChatStreamDependencies) => async function* streamChatResponse(
    query: string,
    sessionId: string,
    clientTurnId: string,
    signal: AbortSignal,
    history: Message[],
    fileIds?: string[],
    knowledgePageIds?: string[],
    parentMessageId?: string,
    promptUsages?: PromptUsage[],
    modelName?: string,
    mode?: ChatInteractionMode,
    agentMentions?: ChatAgentMention[],
    resume?: AssistantStreamResumeOptions,
): AsyncGenerator<UniversalStreamResponse, void, undefined> {
    const historyDto = history
        .filter(m => m.text && m.text.trim().length > 0)
        .slice(-CHAT_HISTORY_CONTEXT_LIMIT)
        .map(m => ({type: m.type.toUpperCase(), content: m.text}));

    const endpoint = '/orchestrator/ask-stream';
    const identityHeaders = buildIdentityHeaders(endpoint);
    const body = {
        query,
        sessionId,
        clientTurnId,
        history: historyDto,
        fileIds,
        knowledgePageIds,
        parentMessageId,
        promptUsages,
        modelName: modelName || undefined,
        mode: mode || undefined,
        agentMentions: agentMentions && agentMentions.length > 0 ? agentMentions : undefined
    };

    let lastEventId = comparableIdentity(resume?.lastAppliedEventId) ?? undefined;
    let lastSequence = Number.isSafeInteger(resume?.lastAppliedSequence)
        ? Number(resume?.lastAppliedSequence)
        : -1;
    if ((lastEventId === undefined) !== (lastSequence === -1)) {
        throw new AssistantStreamProtocolError('Assistant replay cursor requires both eventId and sequence');
    }
    let expectedCorrelationId = comparableIdentity(resume?.expectedCorrelationId ?? clientTurnId);
    const expectedSessionId = comparableIdentity(sessionId);
    let attempt = 0;
    while (attempt < 3) {
        attempt += 1;
        let terminalSeen = false;
        try {
            const response = await fetch(`${apiBaseUrl}${endpoint}`, {
                method: 'POST',
                credentials: 'same-origin',
                headers: {
                    'Content-Type': 'application/json',
                    'Accept': 'text/event-stream',
                    'X-Assistant-Event-Version': '1',
                    ...(lastEventId ? {'Last-Event-ID': lastEventId} : {}),
                    ...identityHeaders,
                },
                body: JSON.stringify(body),
                signal,
            });
            if (response.status === 410 && lastEventId) {
                throw new AssistantStreamCursorExpiredError(sessionId, clientTurnId, lastEventId);
            }
            for await (const event of processSSEResponse(response)) {
                const metadata = assistantStreamEventMetadata(event);
                if (!metadata) {
                    throw new AssistantStreamProtocolError('Versioned chat stream returned an event without a v1 envelope');
                }

                const correlationId = comparableIdentity(metadata.correlationId);
                if (!expectedCorrelationId) expectedCorrelationId = correlationId;
                if (!correlationId || correlationId !== expectedCorrelationId) {
                    throw new AssistantStreamProtocolError('Assistant event correlationId does not match the client turn');
                }
                if (!metadata.sessionId || comparableIdentity(metadata.sessionId) !== expectedSessionId) {
                    throw new AssistantStreamProtocolError('Assistant event sessionId does not match the requested session');
                }

                if (metadata.sequence < lastSequence) {
                    continue;
                }
                if (metadata.sequence === lastSequence) {
                    if (comparableIdentity(metadata.eventId) !== comparableIdentity(lastEventId)) {
                        throw new AssistantStreamProtocolError('Assistant stream reused a sequence with a different eventId');
                    }
                    terminalSeen ||= metadata.terminal;
                    continue;
                }
                if (metadata.sequence !== lastSequence + 1) {
                    throw new AssistantStreamProtocolError(
                        `Assistant stream sequence gap: expected ${lastSequence + 1}, received ${metadata.sequence}`,
                    );
                }

                yield event;
                // The consumer applies the event synchronously before requesting the next item. Advancing
                // the durable cursor here prevents malformed or failed applications from being acknowledged.
                resume?.onEventApplied?.(metadata);
                lastEventId = metadata.eventId;
                lastSequence = metadata.sequence;
                terminalSeen ||= metadata.terminal;
            }
            if (terminalSeen) return;
            throw new Error('Assistant event stream ended before a terminal event');
        } catch (error) {
            if (
                error instanceof AssistantStreamCursorExpiredError
                || signal.aborted
                || (error instanceof DOMException && error.name === 'AbortError')
                || attempt >= 3
                || !retryable(error)
            ) {
                throw error;
            }
            await waitBeforeRetry(attempt, signal);
        }
    }
};
