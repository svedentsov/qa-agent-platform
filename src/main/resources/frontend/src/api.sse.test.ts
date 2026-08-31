import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  AssistantStreamCursorExpiredError,
  AssistantStreamProtocolError,
  parseSSEEvent,
  streamChatResponse,
} from './api';

const SESSION_ID = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
const CLIENT_TURN_ID = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb';
const RUN_ID = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc';

const eventId = (sequence: number): string => (
  `dddddddd-dddd-4ddd-8ddd-${String(sequence + 1).padStart(12, '0')}`
);

const assistantFrame = (
  eventType: string,
  payload: Record<string, unknown>,
  sequence = 0,
  options: {
    id?: string;
    envelopeId?: string;
    correlationId?: string;
    sessionId?: string | null;
  } = {},
): string => {
  const id = options.id ?? eventId(sequence);
  const envelope = {
    schemaVersion: 1,
    eventId: options.envelopeId ?? id,
    sequence,
    runId: RUN_ID,
    sessionId: options.sessionId === undefined ? SESSION_ID : options.sessionId,
    correlationId: options.correlationId ?? CLIENT_TURN_ID,
    provenance: 'REAL',
    eventType,
    occurredAt: `2026-07-11T10:00:${String(sequence).padStart(2, '0')}.000Z`,
    payload,
  };
  return `id: ${id}\nevent: assistant.v1.${eventType}\ndata: ${JSON.stringify(envelope)}\n\n`;
};

const response = (...frames: string[]): Response => new Response(frames.join(''), {
  status: 200,
  headers: {'Content-Type': 'text/event-stream'},
});

describe('parseSSEEvent', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('parses a single data event', () => {
    expect(parseSSEEvent('data: {"type":"content","text":"Hello"}')).toEqual({
      type: 'content',
      text: 'Hello',
    });
  });

  it('parses workflow trace events', () => {
    expect(parseSSEEvent('data: {"type":"workflow_trace","event":"workflow_completed","details":{"status":"COMPLETED"}}')).toEqual({
      type: 'workflow_trace',
      event: 'workflow_completed',
      details: {
        status: 'COMPLETED',
      },
    });
  });

  it('unwraps versioned assistant envelopes for the existing consumer', () => {
    expect(parseSSEEvent(assistantFrame('content', {text: 'durable hello'}))).toEqual({
      type: 'content',
      text: 'durable hello',
    });
    expect(parseSSEEvent(assistantFrame('failed', {
      error: {code: 'PROVIDER_FAILURE', safeMessage: 'Safe failure', diagnosticReference: 'diag-1'},
      outcome: 'PROVIDER_ERROR',
    }))).toEqual({
      type: 'error',
      message: 'Safe failure',
      outcome: 'PROVIDER_ERROR',
      errorCode: 'PROVIDER_FAILURE',
      diagnosticReference: 'diag-1',
    });
  });

  it('keeps transport-only citation metadata untrusted until canonical history refetch', () => {
    const parsed = parseSSEEvent(assistantFrame('sources', {
      sources: [{
        sourceName: 'Transport source',
        textSnippet: 'Transport-only excerpt',
        chunkId: 'chunk-1',
        similarityScore: 0.9,
        metadata: {
          citationId: '11111111-1111-4111-8111-111111111111',
          evidenceId: '22222222-2222-4222-8222-222222222222',
          sourceId: '33333333-3333-4333-8333-333333333333',
          versionId: '44444444-4444-4444-8444-444444444444',
          contentHash: 'a'.repeat(64),
        },
      }],
      querySteps: [],
    }));

    expect(parsed).toMatchObject({
      type: 'sources',
      sources: [{
        metadata: {
          transportValidationStatus: 'UNVERIFIED',
        },
      }],
    });
  });

  it('rejects internally inconsistent citation lineage aliases', () => {
    expect(() => parseSSEEvent(assistantFrame('sources', {
      sources: [{
        sourceName: 'Tampered source',
        textSnippet: 'Same text with changed coordinates',
        chunkId: 'chunk-1',
        metadata: {
          citationId: '11111111-1111-4111-8111-111111111111',
          evidenceId: '22222222-2222-4222-8222-222222222222',
          sourceId: '33333333-3333-4333-8333-333333333333',
          source_id: '99999999-9999-4999-8999-999999999999',
          versionId: '44444444-4444-4444-8444-444444444444',
          contentHash: 'a'.repeat(64),
        },
      }],
      querySteps: [],
    }))).toThrowError(AssistantStreamProtocolError);
  });

  it('rejects an SSE id that differs from the envelope eventId', () => {
    expect(() => parseSSEEvent(assistantFrame('content', {text: 'unsafe'}, 0, {
      envelopeId: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',
    }))).toThrowError(AssistantStreamProtocolError);
  });

  it('validates and exposes known artifact events', () => {
    expect(parseSSEEvent(assistantFrame('artifact', {
      artifact: {
        artifactId: 'report-1',
        kind: 'TEST_REPORT',
        mediaType: 'application/json',
        checksum: 'sha256:abc',
        length: 42,
        verificationStatus: 'VERIFIED',
        sessionId: SESSION_ID,
      },
    }))).toEqual({
      type: 'artifact',
      artifact: {
        artifactId: 'report-1',
        kind: 'TEST_REPORT',
        mediaType: 'application/json',
        checksum: 'sha256:abc',
        length: 42,
        verificationStatus: 'VERIFIED',
        sessionId: SESSION_ID,
      },
    });
  });

  it('joins multi-line data fields and ignores comments', () => {
    expect(parseSSEEvent(': keepalive\ndata: {"type":"content",\ndata: "text":"Hello world"}')).toEqual({
      type: 'content',
      text: 'Hello world',
    });
  });

  it('ignores empty events and done sentinels', () => {
    expect(parseSSEEvent(': keepalive')).toBeNull();
    expect(parseSSEEvent('data: [DONE]')).toBeNull();
  });

  it('sends explicit generic agent mode without concrete agent mentions', async () => {
    const fetchMock = vi.fn().mockResolvedValue(response(
      assistantFrame('completed', {message: 'ok', outcome: 'SUCCEEDED'}),
    ));
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      'Build a stabilization checklist',
      SESSION_ID,
      CLIENT_TURN_ID,
      new AbortController().signal,
      [],
      undefined,
      undefined,
      undefined,
      undefined,
      undefined,
      'AGENT',
    )) {
      events.push(event);
    }

    const [, requestInit] = fetchMock.mock.calls[0];
    const body = JSON.parse(requestInit.body as string);

    expect(events).toEqual([{ type: 'done', message: 'ok', outcome: 'SUCCEEDED' }]);
    expect(fetchMock).toHaveBeenCalledWith('/api/v1/orchestrator/ask-stream', expect.any(Object));
    expect(requestInit.credentials).toBe('same-origin');
    expect(body).toMatchObject({
      query: 'Build a stabilization checklist',
      sessionId: SESSION_ID,
      clientTurnId: CLIENT_TURN_ID,
      mode: 'AGENT',
    });
    expect(body.agentMentions).toBeUndefined();
  });

  it('serializes at most the last ten prior messages', async () => {
    const fetchMock = vi.fn().mockResolvedValue(response(
      assistantFrame('completed', {message: 'ok', outcome: 'SUCCEEDED'}),
    ));
    vi.stubGlobal('fetch', fetchMock);
    const history = Array.from({length: 12}, (_, index) => ({
      id: `message-${index}`,
      type: index % 2 === 0 ? 'user' as const : 'assistant' as const,
      text: `history ${index}`,
      createdAt: `2026-08-29T10:00:${String(index).padStart(2, '0')}.000Z`,
    }));

    for await (const _event of streamChatResponse(
      'current query',
      SESSION_ID,
      CLIENT_TURN_ID,
      new AbortController().signal,
      history,
    )) {
      // Consume the terminal stream so the request body can be asserted below.
    }

    const body = JSON.parse((fetchMock.mock.calls[0][1] as RequestInit).body as string);
    expect(body.query).toBe('current query');
    expect(body.history).toEqual(history.slice(-10).map(message => ({
      type: message.type.toUpperCase(),
      content: message.text,
    })));
    expect(body.history).toHaveLength(10);
  });

  it('resumes an interrupted versioned stream from Last-Event-ID without resubmitting effects', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(response(assistantFrame('content', {text: 'first'}, 0)))
      .mockResolvedValueOnce(response(assistantFrame('completed', {message: 'done', outcome: 'SUCCEEDED'}, 1)));
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      'resume me', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
      undefined, undefined, undefined, undefined, undefined, 'AGENT',
    )) events.push(event);

    expect(events).toEqual([
      {type: 'content', text: 'first'},
      {type: 'done', message: 'done', outcome: 'SUCCEEDED'},
    ]);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect((fetchMock.mock.calls[1][1] as RequestInit).headers).toMatchObject({
      'Last-Event-ID': eventId(0),
      'X-Assistant-Event-Version': '1',
    });
    const firstBody = JSON.parse((fetchMock.mock.calls[0][1] as RequestInit).body as string);
    const resumedBody = JSON.parse((fetchMock.mock.calls[1][1] as RequestInit).body as string);
    expect(firstBody.clientTurnId).toBe(CLIENT_TURN_ID);
    expect(resumedBody).toEqual(firstBody);
  });

  it('reuses one client turn id when transport fails before the first SSE event', async () => {
    const fetchMock = vi.fn()
      .mockRejectedValueOnce(new TypeError('connection reset'))
      .mockResolvedValueOnce(response(assistantFrame('completed', {message: 'ok', outcome: 'SUCCEEDED'})));
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      'retry before cursor',
      SESSION_ID,
      CLIENT_TURN_ID,
      new AbortController().signal,
      [],
    )) events.push(event);

    expect(events).toEqual([{type: 'done', message: 'ok', outcome: 'SUCCEEDED'}]);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    const firstBody = JSON.parse((fetchMock.mock.calls[0][1] as RequestInit).body as string);
    const retriedBody = JSON.parse((fetchMock.mock.calls[1][1] as RequestInit).body as string);
    expect(retriedBody).toEqual(firstBody);
    expect(firstBody.clientTurnId).toBe(CLIENT_TURN_ID);
  });

  it('does not advance the cursor for malformed v1 events', async () => {
    const malformed = `id: ${eventId(0)}\nevent: assistant.v1.content\ndata: {not-json}\n\n`;
    const fetchMock = vi.fn().mockImplementation(() => response(malformed));
    const applied = vi.fn();
    vi.stubGlobal('fetch', fetchMock);

    const consume = async () => {
      for await (const _event of streamChatResponse(
        'malformed', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
        undefined, undefined, undefined, undefined, undefined, 'AGENT', undefined,
        {onEventApplied: applied},
      )) {
        // no-op
      }
    };

    await expect(consume()).rejects.toBeInstanceOf(AssistantStreamProtocolError);
    expect(applied).not.toHaveBeenCalled();
    expect(fetchMock).toHaveBeenCalledTimes(3);
    for (const [, init] of fetchMock.mock.calls) {
      expect((init as RequestInit).headers).not.toMatchObject({'Last-Event-ID': expect.anything()});
    }
  });

  it('ignores duplicates and reconnects from the last applied cursor after a sequence gap', async () => {
    const first = assistantFrame('content', {text: 'once'}, 0);
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(response(
        first,
        first,
        assistantFrame('content', {text: 'must-not-apply'}, 2),
      ))
      .mockResolvedValueOnce(response(
        first,
        assistantFrame('completed', {message: 'done', outcome: 'SUCCEEDED'}, 1),
      ));
    const applied: number[] = [];
    const sideEffects: string[] = [];
    vi.stubGlobal('fetch', fetchMock);

    for await (const event of streamChatResponse(
      'gap', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
      undefined, undefined, undefined, undefined, undefined, 'AGENT', undefined,
      {onEventApplied: metadata => applied.push(metadata.sequence)},
    )) {
      if (event.type === 'content') sideEffects.push(event.text);
    }

    expect(sideEffects).toEqual(['once']);
    expect(applied).toEqual([0, 1]);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect((fetchMock.mock.calls[1][1] as RequestInit).headers).toMatchObject({
      'Last-Event-ID': eventId(0),
    });
    const firstBody = JSON.parse((fetchMock.mock.calls[0][1] as RequestInit).body as string);
    const secondBody = JSON.parse((fetchMock.mock.calls[1][1] as RequestInit).body as string);
    expect(secondBody.clientTurnId).toBe(CLIENT_TURN_ID);
    expect(secondBody).toEqual(firstBody);
  });

  it('fails closed on correlation mismatch without applying the event', async () => {
    const wrongCorrelation = 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee';
    const fetchMock = vi.fn().mockImplementation(() => response(
      assistantFrame('content', {text: 'unsafe'}, 0, {correlationId: wrongCorrelation}),
    ));
    const applied = vi.fn();
    vi.stubGlobal('fetch', fetchMock);

    const consume = async () => {
      for await (const _event of streamChatResponse(
        'mismatch', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
        undefined, undefined, undefined, undefined, undefined, 'AGENT', undefined,
        {onEventApplied: applied},
      )) {
        // no-op
      }
    };

    await expect(consume()).rejects.toThrow('correlationId');
    expect(applied).not.toHaveBeenCalled();
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it('fails closed on session mismatch and keeps the next turn usable', async () => {
    const wrongSession = 'ffffffff-ffff-4fff-8fff-ffffffffffff';
    const fetchMock = vi.fn()
      .mockImplementationOnce(() => response(
        assistantFrame('content', {text: 'cross-chat'}, 0, {sessionId: wrongSession}),
      ))
      .mockImplementationOnce(() => response(
        assistantFrame('content', {text: 'cross-chat'}, 0, {sessionId: wrongSession}),
      ))
      .mockImplementationOnce(() => response(
        assistantFrame('content', {text: 'cross-chat'}, 0, {sessionId: wrongSession}),
      ))
      .mockResolvedValueOnce(response(
        assistantFrame('completed', {message: 'next turn works', outcome: 'SUCCEEDED'}),
      ));
    const applied = vi.fn();
    vi.stubGlobal('fetch', fetchMock);

    const consumeMismatched = async () => {
      for await (const _event of streamChatResponse(
        'wrong session', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
        undefined, undefined, undefined, undefined, undefined, 'AGENT', undefined,
        {onEventApplied: applied},
      )) {
        // no-op
      }
    };

    await expect(consumeMismatched()).rejects.toThrow('sessionId');
    expect(applied).not.toHaveBeenCalled();

    const nextEvents = [];
    for await (const event of streamChatResponse(
      'healthy next turn', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
    )) nextEvents.push(event);
    expect(nextEvents).toEqual([{type: 'done', message: 'next turn works', outcome: 'SUCCEEDED'}]);
  });

  it('recovers through malformed and unsupported versioned frames from canonical replay', async () => {
    const malformed = `id: ${eventId(0)}\nevent: assistant.v1.content\ndata: {not-json}\n\n`;
    const futureEnvelope = {
      schemaVersion: 2,
      eventId: eventId(0),
      sequence: 0,
      runId: RUN_ID,
      sessionId: SESSION_ID,
      correlationId: CLIENT_TURN_ID,
      provenance: 'REAL',
      eventType: 'future',
      occurredAt: '2026-07-11T10:00:00.000Z',
      payload: {text: 'must not apply'},
    };
    const future = `id: ${eventId(0)}\nevent: assistant.v2.future\ndata: ${JSON.stringify(futureEnvelope)}\n\n`;
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(response(malformed))
      .mockResolvedValueOnce(response(future))
      .mockResolvedValueOnce(response(
        assistantFrame('completed', {message: 'canonical terminal', outcome: 'SUCCEEDED'}),
      ));
    const applied = vi.fn();
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      'protocol recovery', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
      undefined, undefined, undefined, undefined, undefined, 'AGENT', undefined,
      {onEventApplied: applied},
    )) events.push(event);

    expect(events).toEqual([{type: 'done', message: 'canonical terminal', outcome: 'SUCCEEDED'}]);
    expect(applied).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledTimes(3);
    for (const [, init] of fetchMock.mock.calls) {
      expect((init as RequestInit).headers).not.toMatchObject({'Last-Event-ID': expect.anything()});
    }
  });

  it('retries a pre-acceptance 503 with the identical client turn contract', async () => {
    const unavailable = new Response(
      JSON.stringify({message: 'gateway unavailable before acceptance'}),
      {status: 503, headers: {'Content-Type': 'application/json'}},
    );
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(unavailable)
      .mockResolvedValueOnce(new Response(
        JSON.stringify({message: 'gateway unavailable before acceptance'}),
        {status: 503, headers: {'Content-Type': 'application/json'}},
      ))
      .mockResolvedValueOnce(response(
        assistantFrame('completed', {message: 'accepted once', outcome: 'SUCCEEDED'}),
      ));
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      'retry gateway', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
    )) events.push(event);

    expect(events).toEqual([{type: 'done', message: 'accepted once', outcome: 'SUCCEEDED'}]);
    expect(fetchMock).toHaveBeenCalledTimes(3);
    const bodies = fetchMock.mock.calls.map(([, init]) => JSON.parse((init as RequestInit).body as string));
    expect(bodies[1]).toEqual(bodies[0]);
    expect(bodies[2]).toEqual(bodies[0]);
    expect(bodies[0].clientTurnId).toBe(CLIENT_TURN_ID);
  });

  it('exposes expired cursor as a typed canonical-refetch path and never restarts the turn', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      JSON.stringify({code: 'CURSOR_EXPIRED'}),
      {status: 410, headers: {'Content-Type': 'application/json'}},
    ));
    vi.stubGlobal('fetch', fetchMock);

    const consume = async () => {
      for await (const _event of streamChatResponse(
        'expired', SESSION_ID, CLIENT_TURN_ID, new AbortController().signal, [],
        undefined, undefined, undefined, undefined, undefined, 'AGENT', undefined,
        {lastAppliedEventId: eventId(0), lastAppliedSequence: 0, expectedCorrelationId: CLIENT_TURN_ID},
      )) {
        // no-op
      }
    };

    await expect(consume()).rejects.toMatchObject({
      name: 'AssistantStreamCursorExpiredError',
      canonicalRefetchRequired: true,
      clientTurnId: CLIENT_TURN_ID,
    });
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect((fetchMock.mock.calls[0][1] as RequestInit).headers).toMatchObject({
      'Last-Event-ID': eventId(0),
    });
  });

  it.each([
    ['regression checklist', 'Build a regression checklist for checkout'],
    ['test case review', 'Review a flaky payment test case'],
    ['bug report summary', 'Summarize this bug report and suggest missing fields'],
    ['knowledge-aware plan', 'Use the selected knowledge page to plan PSP retry tests', ['knowledge-page-1']],
    ['metrics analysis', 'Analyze test run metrics and list quality risks'],
  ])('streams agent-mode UI smoke scenario: %s', async (_label, query, knowledgePageIds?: string[]) => {
    const eventsToStream: Array<[string, Record<string, unknown>]> = [
      ['progress', {stage: 'workflow', message: 'Starting agent workflow...'}],
      ...(knowledgePageIds ? [[
        'sources', {
          sources: [{
          sourceName: 'Checkout KB',
          textSnippet: 'Use retry coverage for temporary PSP failures.',
          chunkId: 'kb-checkout-1',
          metadata: {
            event: 'workflow_context_retrieved',
            policy: 'UNTRUSTED_REFERENCE_ONLY',
          },
        }],
          querySteps: [{
          stepName: 'workflow_context_retrieved',
          description: 'Loaded explicit knowledge context.',
          result: '1 source',
          }],
          finalPrompt: 'workflow_context_retrieved',
        },
      ] as [string, Record<string, unknown>]] : []),
      ['trace', {
        event: 'workflow_completed',
        message: 'Agent workflow trace',
        details: {
          status: 'COMPLETED',
          plan: [{ stepId: 'step-1', agentName: 'test-case-generator', dependencies: [] }],
          steps: [{ agentName: 'test-case-generator', status: 'SUCCESS', summary: 'done' }],
        }
      }],
      ['content', {text: 'Agent workflow completed.'}],
      ['completed', {message: 'Agent workflow completed.', outcome: 'SUCCEEDED'}],
    ];
    const fetchMock = vi.fn().mockResolvedValue(response(
      ...eventsToStream.map(([type, payload], sequence) => assistantFrame(type, payload, sequence)),
    ));
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      query,
      SESSION_ID,
      CLIENT_TURN_ID,
      new AbortController().signal,
      [],
      undefined,
      knowledgePageIds,
      undefined,
      undefined,
      undefined,
      'AGENT',
    )) {
      events.push(event);
    }

    const [, requestInit] = fetchMock.mock.calls[0];
    const body = JSON.parse(requestInit.body as string);

    expect(body).toMatchObject({
      query,
      sessionId: SESSION_ID,
      clientTurnId: CLIENT_TURN_ID,
      mode: 'AGENT',
    });
    if (knowledgePageIds) {
      expect(body.knowledgePageIds).toEqual(knowledgePageIds);
      expect(events.some(event => event.type === 'sources')).toBe(true);
    }
    expect(events.some(event => event.type === 'workflow_trace')).toBe(true);
    expect(events).toContainEqual({ type: 'content', text: 'Agent workflow completed.' });
    expect(events).toContainEqual({ type: 'done', message: 'Agent workflow completed.', outcome: 'SUCCEEDED' });
  });
});
