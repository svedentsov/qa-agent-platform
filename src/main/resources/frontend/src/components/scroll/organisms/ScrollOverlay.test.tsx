import { cleanup, createEvent, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import { ScrollOverlay } from './ScrollOverlay';

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const defineElementMetric = (element: HTMLElement, property: string, value: number) => {
  Object.defineProperty(element, property, {
    configurable: true,
    value,
  });
};

const defineElementRect = (element: HTMLElement, rect: Partial<DOMRect>) => {
  Object.defineProperty(element, 'getBoundingClientRect', {
    configurable: true,
    value: () => ({
      top: 0,
      left: 0,
      right: 0,
      bottom: 0,
      width: 0,
      height: 0,
      x: 0,
      y: 0,
      toJSON: () => ({}),
      ...rect,
    }),
  });
};

const createWheelEvent = (
  element: HTMLElement,
  deltaX: number,
  deltaY: number,
  shiftKey = false,
) => {
  const event = createEvent.wheel(element, { cancelable: true });

  Object.defineProperties(event, {
    deltaMode: { configurable: true, value: 0 },
    deltaX: { configurable: true, value: deltaX },
    deltaY: { configurable: true, value: deltaY },
    shiftKey: { configurable: true, value: shiftKey },
  });

  return event;
};

const defineScrollArea = (
  scrollArea: HTMLElement,
  {
    clientHeight = 300,
    clientWidth = 400,
    scrollHeight = 1_000,
    scrollWidth = 1_000,
  }: Partial<{
    clientHeight: number;
    clientWidth: number;
    scrollHeight: number;
    scrollWidth: number;
  }> = {},
) => {
  defineElementMetric(scrollArea, 'clientHeight', clientHeight);
  defineElementMetric(scrollArea, 'clientWidth', clientWidth);
  defineElementMetric(scrollArea, 'scrollHeight', scrollHeight);
  defineElementMetric(scrollArea, 'scrollWidth', scrollWidth);
  Object.defineProperty(scrollArea, 'scrollTop', {
    configurable: true,
    value: 0,
    writable: true,
  });
  Object.defineProperty(scrollArea, 'scrollLeft', {
    configurable: true,
    value: 0,
    writable: true,
  });
  defineElementRect(scrollArea, {
    top: 0,
    left: 0,
    right: clientWidth,
    bottom: clientHeight,
    width: clientWidth,
    height: clientHeight,
  });
  if (scrollArea.parentElement) {
    defineElementRect(scrollArea.parentElement, {
      top: 0,
      left: 0,
      right: clientWidth,
      bottom: clientHeight,
      width: clientWidth,
      height: clientHeight,
    });
  }
};

describe('ScrollOverlay native vertical and custom horizontal scrolling', () => {
  const originalResizeObserver = globalThis.ResizeObserver;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
  });

  afterEach(() => {
    cleanup();
    document.body.style.userSelect = '';
    (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect = '';
  });

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
  });

  it('uses the browser-native vertical scrollbar without a custom vertical portal', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" hideHorizontalScrollbar scrollRight={false}>
        <div>Tall content</div>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { scrollWidth: 400 });
    fireEvent.scroll(scrollArea);

    await waitFor(() => expect(scrollArea.tabIndex).toBe(0));
    expect(scrollArea.getAttribute('data-native-vertical-scrollbar')).toBe('true');
    expect(document.querySelector('[class*="overlayVertical"]')).toBeNull();
    expect(document.querySelector('[data-orientation="vertical"]')).toBeNull();
  });

  it('does not intercept ordinary vertical wheel input', () => {
    const onWheel = vi.fn();
    render(
      <ScrollOverlay data-testid="scroll-area" scrollRight={false} onWheel={onWheel}>
        <div>Tall content</div>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { scrollWidth: 400 });
    const event = createWheelEvent(scrollArea, 0, 120);
    fireEvent(scrollArea, event);

    expect(onWheel).toHaveBeenCalledTimes(1);
    expect(onWheel.mock.calls[0][0].isDefaultPrevented()).toBe(false);
  });

  it('routes vertical wheel input to an ancestor for nested wide tables', () => {
    const onWheel = vi.fn();
    render(
      <div data-testid="vertical-host" style={{ overflowY: 'auto' }}>
        <ScrollOverlay
          data-testid="scroll-area"
          routeVerticalWheelToAncestor
          scrollRight={false}
          onWheel={onWheel}
        >
          <div>Wide content</div>
        </ScrollOverlay>
      </div>,
    );

    const host = screen.getByTestId('vertical-host') as HTMLDivElement;
    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(host, 'scrollHeight', 800);
    defineElementMetric(host, 'clientHeight', 300);
    Object.defineProperty(host, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });
    defineScrollArea(scrollArea, { clientHeight: 120, scrollHeight: 120 });

    const event = createWheelEvent(scrollArea, 0, 120);
    fireEvent(scrollArea, event);

    expect(onWheel).toHaveBeenCalledTimes(1);
    expect(host.scrollTop).toBe(120);
    expect(onWheel.mock.calls[0][0].isDefaultPrevented()).toBe(true);
  });

  it('keeps horizontal wheel gestures available to the native event path', () => {
    const onWheel = vi.fn();
    render(
      <ScrollOverlay data-testid="scroll-area" routeVerticalWheelToAncestor scrollRight={false} onWheel={onWheel}>
        <div>Wide content</div>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { clientHeight: 120, scrollHeight: 120 });
    scrollArea.scrollLeft = 240;
    const event = createWheelEvent(scrollArea, 120, 0);
    fireEvent(scrollArea, event);

    expect(onWheel).toHaveBeenCalledTimes(1);
    expect(onWheel.mock.calls[0][0].isDefaultPrevented()).toBe(false);
    expect(scrollArea.scrollLeft).toBe(240);
  });

  it('keeps Shift+wheel horizontal navigation and its bounded step', async () => {
    const onWheel = vi.fn();
    render(
      <ScrollOverlay data-testid="scroll-area" scrollRight={false} onWheel={onWheel}>
        <div>Wide content</div>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { clientHeight: 120, scrollHeight: 120 });
    scrollArea.scrollLeft = 240;
    const event = createWheelEvent(scrollArea, 0, 120, true);
    fireEvent(scrollArea, event);

    await waitFor(() => expect(scrollArea.scrollLeft).toBe(312));
    expect(onWheel).toHaveBeenCalledTimes(1);
    expect(onWheel.mock.calls[0][0].isDefaultPrevented()).toBe(true);
  });

  it('renders the existing custom overlay only for horizontal overflow', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" keepScrollbarsVisible scrollRight={false}>
        <div>Wide content</div>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { clientHeight: 120, scrollHeight: 120 });
    fireEvent.scroll(scrollArea);

    const horizontalOverlay = await waitFor(() => {
      const element = document.querySelector('[class*="overlayHorizontal"]') as HTMLDivElement | null;
      expect(element).not.toBeNull();
      return element as HTMLDivElement;
    });
    expect(horizontalOverlay.getAttribute('data-orientation')).toBe('horizontal');
    expect(horizontalOverlay.getAttribute('data-state')).toBe('visible');
    expect(document.querySelector('[class*="overlayVertical"]')).toBeNull();
  });

  it('can hide the horizontal overlay without changing scroll state', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" hideHorizontalScrollbar scrollRight={false}>
        <div>Wide content</div>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { clientHeight: 120, scrollHeight: 120 });
    scrollArea.scrollLeft = 240;
    fireEvent.scroll(scrollArea);

    await waitFor(() => {
      expect(document.querySelector('[class*="overlayHorizontal"]')).toBeNull();
    });
    expect(scrollArea.scrollLeft).toBe(240);
  });

  it('preserves idle visibility behavior for the horizontal overlay', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" hideScrollbarsWhenIdle scrollRight={false}>
        <div>Wide content</div>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { clientHeight: 120, scrollHeight: 120 });
    fireEvent.scroll(scrollArea);

    const overlay = await waitFor(() => {
      const element = document.querySelector('[class*="overlayHorizontal"]') as HTMLDivElement | null;
      expect(element?.className).toContain('overlayHiddenIdle');
      return element as HTMLDivElement;
    });
    fireEvent.mouseEnter(scrollArea);

    await waitFor(() => expect(overlay.className).toContain('overlayVisible'));
  });

  it('keeps the drag interaction shield for the horizontal thumb', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" keepScrollbarsVisible scrollRight={false}>
        <button type="button">Underlying action</button>
      </ScrollOverlay>,
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineScrollArea(scrollArea, { clientHeight: 120, scrollHeight: 120 });
    fireEvent.scroll(scrollArea);

    const thumb = await waitFor(() => {
      const element = document.querySelector('[data-scrollbar-thumb="true"]') as HTMLDivElement | null;
      expect(element).not.toBeNull();
      return element as HTMLDivElement;
    });
    fireEvent.mouseDown(thumb, { button: 0, clientX: 20 });

    await waitFor(() => {
      expect(document.querySelector('[data-scrollbar-interaction-shield="true"]')).not.toBeNull();
      expect(document.body.style.userSelect).toBe('none');
    });
    fireEvent.mouseMove(document, { clientX: 80 });
    fireEvent.mouseUp(document);

    await waitFor(() => {
      expect(document.querySelector('[data-scrollbar-interaction-shield="true"]')).toBeNull();
      expect(document.body.style.userSelect).toBe('');
    });
  });
});
