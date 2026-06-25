import { afterEach, describe, expect, it, vi } from 'vitest';
import { parseSSEEvent, streamChatResponse } from './api';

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
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      'data: {"type":"done","message":"ok"}\n\n',
      {
        status: 200,
        headers: {
          'Content-Type': 'text/event-stream',
        },
      },
    ));
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      'Build a stabilization checklist',
      'session-1',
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

    expect(events).toEqual([{ type: 'done', message: 'ok' }]);
    expect(fetchMock).toHaveBeenCalledWith('/api/v1/orchestrator/ask-stream', expect.any(Object));
    expect(body).toMatchObject({
      query: 'Build a stabilization checklist',
      sessionId: 'session-1',
      mode: 'AGENT',
    });
    expect(body.agentMentions).toBeUndefined();
  });

  it.each([
    ['regression checklist', 'Build a regression checklist for checkout'],
    ['test case review', 'Review a flaky payment test case'],
    ['bug report summary', 'Summarize this bug report and suggest missing fields'],
    ['knowledge-aware plan', 'Use the selected knowledge page to plan PSP retry tests', ['knowledge-page-1']],
    ['metrics analysis', 'Analyze test run metrics and list quality risks'],
  ])('streams agent-mode UI smoke scenario: %s', async (_label, query, knowledgePageIds?: string[]) => {
    const sseEvents = [
      { type: 'status_update', text: 'Starting agent workflow...' },
      ...(knowledgePageIds ? [{
        type: 'sources',
        sources: [{
          sourceName: 'Checkout KB',
          textSnippet: 'Use retry coverage for temporary PSP failures.',
          chunkId: 'kb-checkout-1',
          metadata: {
            event: 'workflow_context_retrieved',
            policy: 'UNTRUSTED_REFERENCE_ONLY',
          },
        }],
        queryFormationHistory: [{
          stepName: 'workflow_context_retrieved',
          description: 'Loaded explicit knowledge context.',
          result: '1 source',
        }],
        finalPrompt: 'workflow_context_retrieved',
      }] : []),
      {
        type: 'workflow_trace',
        event: 'workflow_completed',
        message: 'Agent workflow trace',
        details: {
          status: 'COMPLETED',
          plan: [{ stepId: 'step-1', agentName: 'test-case-generator', dependencies: [] }],
          steps: [{ agentName: 'test-case-generator', status: 'SUCCESS', summary: 'done' }],
        },
      },
      { type: 'content', text: 'Agent workflow completed.' },
      { type: 'done', message: 'Agent workflow completed.' },
    ];
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      sseEvents.map(event => `data: ${JSON.stringify(event)}\n\n`).join(''),
      {
        status: 200,
        headers: {
          'Content-Type': 'text/event-stream',
        },
      },
    ));
    vi.stubGlobal('fetch', fetchMock);

    const events = [];
    for await (const event of streamChatResponse(
      query,
      'session-1',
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
      sessionId: 'session-1',
      mode: 'AGENT',
    });
    if (knowledgePageIds) {
      expect(body.knowledgePageIds).toEqual(knowledgePageIds);
      expect(events.some(event => event.type === 'sources')).toBe(true);
    }
    expect(events.some(event => event.type === 'workflow_trace')).toBe(true);
    expect(events).toContainEqual({ type: 'content', text: 'Agent workflow completed.' });
    expect(events).toContainEqual({ type: 'done', message: 'Agent workflow completed.' });
  });
});
