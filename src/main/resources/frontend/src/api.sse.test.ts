import { describe, expect, it } from 'vitest';
import { parseSSEEvent } from './api';

describe('parseSSEEvent', () => {
  it('parses a single data event', () => {
    expect(parseSSEEvent('data: {"type":"content","text":"Hello"}')).toEqual({
      type: 'content',
      text: 'Hello',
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
});
