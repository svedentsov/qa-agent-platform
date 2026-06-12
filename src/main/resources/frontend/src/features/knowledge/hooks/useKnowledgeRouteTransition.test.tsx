import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useKnowledgeRouteTransition } from './useKnowledgeRouteTransition';

const routerMock = vi.hoisted(() => ({
  navigate: vi.fn(),
  route: {
    pathname: '/knowledge',
    search: '',
  },
}));

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: routerMock.route.pathname,
    search: routerMock.route.search,
    sessionId: null,
    navigate: routerMock.navigate,
  }),
}));

const setReducedMotion = (matches: boolean) => {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: vi.fn().mockReturnValue({
      matches,
      media: '(prefers-reduced-motion: reduce)',
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }),
  });
};

describe('useKnowledgeRouteTransition', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    routerMock.navigate.mockClear();
    routerMock.route.pathname = '/knowledge';
    routerMock.route.search = '';
    setReducedMotion(false);
    (document as unknown as { startViewTransition?: unknown }).startViewTransition = undefined;
    document.documentElement.className = '';
  });

  afterEach(() => {
    vi.runOnlyPendingTimers();
    vi.useRealTimers();
    document.documentElement.className = '';
  });

  it('uses a fallback exit and enter animation before navigating', () => {
    const { result } = renderHook(() => useKnowledgeRouteTransition());

    act(() => {
      result.current.navigateWithTransition('/knowledge/page-2');
    });

    expect(routerMock.navigate).not.toHaveBeenCalled();
    expect(document.documentElement.classList.contains('knowledge-route-transition-exit')).toBe(true);

    act(() => {
      vi.advanceTimersByTime(120);
    });

    expect(routerMock.navigate).toHaveBeenCalledWith('/knowledge/page-2');
    expect(document.documentElement.classList.contains('knowledge-route-transition-exit')).toBe(false);
    expect(document.documentElement.classList.contains('knowledge-route-transition-enter')).toBe(true);

    act(() => {
      vi.advanceTimersByTime(180);
    });

    expect(document.documentElement.classList.contains('knowledge-route-transition-enter')).toBe(false);
  });

  it('navigates immediately when reduced motion is requested', () => {
    setReducedMotion(true);
    const { result } = renderHook(() => useKnowledgeRouteTransition());

    act(() => {
      result.current.navigateWithTransition('/knowledge/page-2');
    });

    expect(routerMock.navigate).toHaveBeenCalledWith('/knowledge/page-2');
    expect(document.documentElement.className).toBe('');
  });

  it('clears transition classes when navigation throws', () => {
    const { result } = renderHook(() => useKnowledgeRouteTransition());
    routerMock.navigate.mockImplementationOnce(() => {
      throw new Error('route render failed');
    });

    act(() => {
      result.current.navigateWithTransition('/knowledge/page-2');
    });

    let thrownError: unknown;
    try {
      act(() => {
        vi.advanceTimersByTime(120);
      });
    } catch (error) {
      thrownError = error;
    }

    expect(thrownError).toBeInstanceOf(Error);
    expect((thrownError as Error).message).toBe('route render failed');
    expect(document.documentElement.classList.contains('knowledge-route-transition-exit')).toBe(false);
    expect(document.documentElement.classList.contains('knowledge-route-transition-enter')).toBe(false);
  });
});
