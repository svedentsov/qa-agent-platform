import { cleanup, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { usePipelineEvents } from './usePipelineEvents';

class MockEventSource {
  static instances: MockEventSource[] = [];

  onerror: ((event: Event) => void) | null = null;
  onmessage: ((event: MessageEvent) => void) | null = null;
  onopen: ((event: Event) => void) | null = null;
  readyState = 0;
  close = vi.fn(() => {
    this.readyState = 2;
  });

  constructor(public readonly url: string) {
    MockEventSource.instances.push(this);
  }
}

describe('usePipelineEvents', () => {
  beforeEach(() => {
    MockEventSource.instances = [];
    vi.stubGlobal('EventSource', MockEventSource);
  });

  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
  });

  it('does not open EventSource while disabled', () => {
    renderHook(() => usePipelineEvents({ enabled: false }));

    expect(MockEventSource.instances).toHaveLength(0);
  });

  it('opens an execution stream when enabled with execution id', () => {
    renderHook(() => usePipelineEvents({ executionId: 'execution-1' }));

    expect(MockEventSource.instances).toHaveLength(1);
    expect(MockEventSource.instances[0].url).toBe('/api/v1/pipelines/executions/execution-1/stream');
  });

  it('closes the active stream when disabled', () => {
    const { rerender } = renderHook(
      ({ enabled }) => usePipelineEvents({ executionId: 'execution-1', enabled }),
      { initialProps: { enabled: true } }
    );

    const eventSource = MockEventSource.instances[0];
    rerender({ enabled: false });

    expect(eventSource.close).toHaveBeenCalled();
  });
});
