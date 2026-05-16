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

const createWheelEvent = (element: HTMLElement, deltaX: number, deltaY: number) => {
  const event = createEvent.wheel(element, {
    cancelable: true,
  });

  Object.defineProperties(event, {
    deltaMode: { configurable: true, value: 0 },
    deltaX: { configurable: true, value: deltaX },
    deltaY: { configurable: true, value: deltaY },
  });

  return event;
};

const renderScrollableOverlay = () => {
  const onWheel = vi.fn();

  render(
    <div data-testid="vertical-host" style={{ overflowY: 'auto' }}>
      <ScrollOverlay data-testid="scroll-area" routeVerticalWheelToAncestor scrollRight={false} onWheel={onWheel}>
        <div>Wide table content</div>
      </ScrollOverlay>
    </div>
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

  defineElementMetric(scrollArea, 'scrollWidth', 1000);
  defineElementMetric(scrollArea, 'clientWidth', 400);
  defineElementMetric(scrollArea, 'scrollHeight', 120);
  defineElementMetric(scrollArea, 'clientHeight', 120);
  Object.defineProperty(scrollArea, 'scrollLeft', {
    configurable: true,
    value: 240,
    writable: true,
  });

  return { host, onWheel, scrollArea };
};

describe('ScrollOverlay wheel routing', () => {
  const originalResizeObserver = globalThis.ResizeObserver;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
  });

  afterEach(cleanup);

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
  });

  it('keeps horizontal wheel gestures available for table scrolling', () => {
    const { host, onWheel, scrollArea } = renderScrollableOverlay();
    const event = createWheelEvent(scrollArea, 120, 0);

    fireEvent(scrollArea, event);

    expect(onWheel).toHaveBeenCalledTimes(1);
    expect(onWheel.mock.calls[0][0].isDefaultPrevented()).toBe(false);
    expect(host.scrollTop).toBe(0);
    expect(scrollArea.scrollLeft).toBe(240);
  });

  it('routes vertical wheel gestures to the nearest vertical scroll host', () => {
    const { host, onWheel, scrollArea } = renderScrollableOverlay();
    const event = createWheelEvent(scrollArea, 0, 120);

    fireEvent(scrollArea, event);

    expect(onWheel).toHaveBeenCalledTimes(1);
    expect(host.scrollTop).toBe(120);
    expect(scrollArea.scrollLeft).toBe(240);
    expect(onWheel.mock.calls[0][0].isDefaultPrevented()).toBe(true);
  });

  it('can hide the horizontal overlay while preserving scroll state', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" hideHorizontalScrollbar scrollRight={false}>
        <div>Wide content</div>
      </ScrollOverlay>
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(scrollArea, 'scrollWidth', 1000);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    defineElementMetric(scrollArea, 'scrollHeight', 120);
    defineElementMetric(scrollArea, 'clientHeight', 120);
    Object.defineProperty(scrollArea, 'scrollLeft', {
      configurable: true,
      value: 240,
      writable: true,
    });

    fireEvent.scroll(scrollArea);

    await waitFor(() => {
      expect(document.querySelector('[class*="overlayHorizontal"]')).toBeNull();
    });
    expect(scrollArea.scrollLeft).toBe(240);
  });

  it('scrolls the container when the mouse wheel is over the vertical overlay', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" hideHorizontalScrollbar scrollRight={false}>
        <div>Tall content</div>
      </ScrollOverlay>
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(scrollArea, 'scrollWidth', 400);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    defineElementMetric(scrollArea, 'scrollHeight', 1000);
    defineElementMetric(scrollArea, 'clientHeight', 300);
    Object.defineProperty(scrollArea, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    fireEvent.scroll(scrollArea);

    const verticalOverlay = await waitFor(() => {
      const overlay = document.querySelector('[class*="overlayVertical"]') as HTMLDivElement | null;
      expect(overlay).not.toBeNull();
      return overlay as HTMLDivElement;
    });
    const event = createWheelEvent(verticalOverlay, 0, 120);

    fireEvent(verticalOverlay, event);

    expect(scrollArea.scrollTop).toBe(120);
  });
});
