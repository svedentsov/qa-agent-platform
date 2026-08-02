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

  it('updates the vertical thumb without remeasuring fixed overlay geometry on native scroll', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" hideHorizontalScrollbar scrollRight={false}>
        <div>Tall content</div>
      </ScrollOverlay>
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(scrollArea, 'scrollWidth', 400);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    const measureScrollHeight = vi.fn(() => 1000);
    Object.defineProperty(scrollArea, 'scrollHeight', {
      configurable: true,
      get: measureScrollHeight,
    });
    defineElementMetric(scrollArea, 'clientHeight', 300);
    Object.defineProperty(scrollArea, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    const measureScrollArea = vi.fn(() => ({
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
      x: 0,
      y: 0,
      toJSON: () => ({}),
    }));
    Object.defineProperty(scrollArea, 'getBoundingClientRect', {
      configurable: true,
      value: measureScrollArea,
    });

    fireEvent.scroll(scrollArea);

    const thumb = await waitFor(() => {
      const element = document.querySelector('[data-scrollbar-thumb="true"]') as HTMLDivElement | null;
      expect(element).not.toBeNull();
      return element as HTMLDivElement;
    });
    await waitFor(() => expect(measureScrollArea).toHaveBeenCalled());
    const measurementsAfterLayout = measureScrollArea.mock.calls.length;
    const dimensionReadsAfterLayout = measureScrollHeight.mock.calls.length;
    const initialThumbPositionClass = thumb.className;

    scrollArea.scrollTop = 120;
    fireEvent.scroll(scrollArea);

    await waitFor(() => expect(thumb.className).not.toBe(initialThumbPositionClass));
    expect(measureScrollArea).toHaveBeenCalledTimes(measurementsAfterLayout);
    expect(measureScrollHeight).toHaveBeenCalledTimes(dimensionReadsAfterLayout);
  });

  it('keeps the idle vertical overlay hidden until the pointer enters the scroll area', async () => {
    render(
      <ScrollOverlay
        data-testid="scroll-area"
        hideHorizontalScrollbar
        hideScrollbarsWhenIdle
        scrollRight={false}
      >
        <div>Tall content</div>
      </ScrollOverlay>
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(scrollArea, 'scrollWidth', 400);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    defineElementMetric(scrollArea, 'scrollHeight', 1000);
    defineElementMetric(scrollArea, 'clientHeight', 300);
    defineElementRect(scrollArea, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    if (scrollArea.parentElement) {
      defineElementRect(scrollArea.parentElement, {
        top: 0,
        left: 0,
        right: 400,
        bottom: 300,
        width: 400,
        height: 300,
      });
    }
    Object.defineProperty(scrollArea, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    const outsidePointerMoveEvent = new Event('pointermove');
    Object.defineProperties(outsidePointerMoveEvent, {
      clientX: { configurable: true, value: 600 },
      clientY: { configurable: true, value: 600 },
    });
    window.dispatchEvent(outsidePointerMoveEvent);
    fireEvent.scroll(scrollArea);

    const verticalOverlay = await waitFor(() => {
      const overlay = document.querySelector('[class*="overlayVertical"]') as HTMLDivElement | null;
      expect(overlay).not.toBeNull();
      expect(overlay?.className).toContain('overlayHiddenIdle');
      return overlay as HTMLDivElement;
    });

    const pointerMoveEvent = new Event('pointermove');
    Object.defineProperties(pointerMoveEvent, {
      clientX: { configurable: true, value: 24 },
      clientY: { configurable: true, value: 24 },
    });
    window.dispatchEvent(pointerMoveEvent);

    await waitFor(() => {
      expect(verticalOverlay.className).toContain('overlayVisible');
    });
  });

  it('uses thin, thick, and suppressed states for a sidebar overlay', async () => {
    const renderOverlay = (hidden = false) => (
      <div data-testid="hover-parent">
        <ScrollOverlay
          data-testid="scroll-area"
          hidden={hidden}
          hideHorizontalScrollbar
          hideScrollbarsWhenIdle
          scrollRight={false}
          verticalOverlayScope="parent"
          verticalScrollbarVariant="sidebar-overlay"
        >
          <div>Tall navigation</div>
        </ScrollOverlay>
      </div>
    );
    const { rerender } = render(renderOverlay());
    const hoverParent = screen.getByTestId('hover-parent') as HTMLDivElement;
    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;

    defineElementMetric(scrollArea, 'scrollWidth', 400);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    defineElementMetric(scrollArea, 'scrollHeight', 1000);
    defineElementMetric(scrollArea, 'clientHeight', 300);
    defineElementRect(scrollArea, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    defineElementRect(hoverParent, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    Object.defineProperty(scrollArea, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    const initialOutsidePointerMoveEvent = new Event('pointermove');
    Object.defineProperties(initialOutsidePointerMoveEvent, {
      clientX: { configurable: true, value: 600 },
      clientY: { configurable: true, value: 600 },
    });
    window.dispatchEvent(initialOutsidePointerMoveEvent);
    fireEvent.scroll(scrollArea);

    const verticalOverlay = await waitFor(() => {
      const overlay = document.querySelector('[data-scrollbar-variant="sidebar-overlay"]') as HTMLDivElement | null;
      expect(overlay).not.toBeNull();
      expect(overlay?.className).toContain('overlayHiddenIdle');
      expect(overlay?.getAttribute('data-scrollbar-emphasis')).toBe('thin');
      expect(overlay?.getAttribute('data-orientation')).toBe('vertical');
      expect(overlay?.getAttribute('data-state')).toBe('hidden');
      expect(overlay?.getAttribute('role')).toBe('none');
      const track = overlay?.querySelector('[data-scrollbar-track="true"]') as HTMLDivElement | null;
      const thumb = overlay?.querySelector('[data-scrollbar-thumb="true"]') as HTMLDivElement | null;
      expect(track).not.toBeNull();
      expect(thumb).not.toBeNull();
      expect(track?.getAttribute('data-orientation')).toBe('vertical');
      expect(thumb?.getAttribute('data-orientation')).toBe('vertical');
      expect(overlay?.querySelector('button')).toBeNull();
      return overlay as HTMLDivElement;
    });

    const pointerMoveEvent = new Event('pointermove');
    Object.defineProperties(pointerMoveEvent, {
      clientX: { configurable: true, value: 24 },
      clientY: { configurable: true, value: 24 },
    });
    window.dispatchEvent(pointerMoveEvent);

    await waitFor(() => {
      expect(verticalOverlay.className).toContain('overlayVisible');
      expect(verticalOverlay.getAttribute('data-state')).toBe('visible');
    });

    const scrollbarPointerMoveEvent = new Event('pointermove');
    Object.defineProperties(scrollbarPointerMoveEvent, {
      clientX: { configurable: true, value: 398 },
      clientY: { configurable: true, value: 24 },
    });
    window.dispatchEvent(scrollbarPointerMoveEvent);
    await waitFor(() => {
      expect(verticalOverlay.getAttribute('data-scrollbar-emphasis')).toBe('thick');
    });

    window.dispatchEvent(pointerMoveEvent);
    await waitFor(() => {
      expect(verticalOverlay.getAttribute('data-scrollbar-emphasis')).toBe('thin');
    });

    rerender(renderOverlay(true));
    await waitFor(() => {
      expect(document.querySelector('[data-scrollbar-variant="sidebar-overlay"]')).toBeNull();
    });
  });

  it('blocks interaction with the interface while the scrollbar thumb is held', async () => {
    render(
      <ScrollOverlay data-testid="scroll-area" hideHorizontalScrollbar scrollRight={false}>
        <button type="button">Underlying action</button>
      </ScrollOverlay>
    );

    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(scrollArea, 'scrollWidth', 400);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    defineElementMetric(scrollArea, 'scrollHeight', 1000);
    defineElementMetric(scrollArea, 'clientHeight', 300);
    defineElementRect(scrollArea, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    Object.defineProperty(scrollArea, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    fireEvent.scroll(scrollArea);

    const thumb = await waitFor(() => {
      const element = document.querySelector('[data-scrollbar-thumb="true"]') as HTMLDivElement | null;
      expect(element).not.toBeNull();
      return element as HTMLDivElement;
    });

    fireEvent.mouseDown(thumb, { button: 0, clientY: 20 });

    await waitFor(() => {
      expect(document.querySelector('[data-scrollbar-interaction-shield="true"]')).not.toBeNull();
      expect(document.querySelector('[data-scrollbar-dragging="true"]')).not.toBeNull();
      expect(document.body.style.userSelect).toBe('none');
    });

    fireEvent.mouseMove(document, { clientY: 80 });
    fireEvent.mouseUp(document);

    await waitFor(() => {
      expect(document.querySelector('[data-scrollbar-interaction-shield="true"]')).toBeNull();
      expect(document.querySelector('[data-scrollbar-dragging="true"]')).toBeNull();
      expect(document.body.style.userSelect).toBe('');
    });
  });

  it('restores the idle vertical overlay when the scroll area is already hovered after remount', async () => {
    render(
      <div data-testid="hover-parent">
        <ScrollOverlay
          data-testid="scroll-area"
          hideHorizontalScrollbar
          hideScrollbarsWhenIdle
          scrollRight={false}
          verticalOverlayScope="parent"
        >
          <div>Tall content</div>
        </ScrollOverlay>
      </div>
    );

    const hoverParent = screen.getByTestId('hover-parent') as HTMLDivElement;
    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(scrollArea, 'scrollWidth', 400);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    defineElementMetric(scrollArea, 'scrollHeight', 1000);
    defineElementMetric(scrollArea, 'clientHeight', 300);
    defineElementRect(scrollArea, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    defineElementRect(hoverParent, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    Object.defineProperty(hoverParent, 'matches', {
      configurable: true,
      value: (selector: string) => selector === ':hover',
    });
    Object.defineProperty(scrollArea, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    fireEvent.scroll(scrollArea);

    await waitFor(() => {
      const verticalOverlay = document.querySelector('[class*="overlayVertical"]') as HTMLDivElement | null;
      expect(verticalOverlay).not.toBeNull();
      expect(verticalOverlay?.className).toContain('overlayVisible');
    });
  });

  it('restores the idle vertical overlay from the last pointer position after remount', async () => {
    const renderOverlay = (instanceKey: string) => (
      <div data-testid="hover-parent">
        <ScrollOverlay
          key={instanceKey}
          data-testid="scroll-area"
          hideHorizontalScrollbar
          hideScrollbarsWhenIdle
          scrollRight={false}
          verticalOverlayScope="parent"
        >
          <div>Tall content</div>
        </ScrollOverlay>
      </div>
    );

    const setupScrollArea = () => {
      const hoverParent = screen.getByTestId('hover-parent') as HTMLDivElement;
      const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
      defineElementMetric(scrollArea, 'scrollWidth', 400);
      defineElementMetric(scrollArea, 'clientWidth', 400);
      defineElementMetric(scrollArea, 'scrollHeight', 1000);
      defineElementMetric(scrollArea, 'clientHeight', 300);
      defineElementRect(scrollArea, {
        top: 0,
        left: 0,
        right: 400,
        bottom: 300,
        width: 400,
        height: 300,
      });
      defineElementRect(hoverParent, {
        top: 0,
        left: 0,
        right: 400,
        bottom: 300,
        width: 400,
        height: 300,
      });
      Object.defineProperty(scrollArea, 'scrollTop', {
        configurable: true,
        value: 0,
        writable: true,
      });
      return scrollArea;
    };

    const { rerender } = render(renderOverlay('before'));
    const firstScrollArea = setupScrollArea();

    const pointerMoveEvent = new Event('pointermove');
    Object.defineProperties(pointerMoveEvent, {
      clientX: { configurable: true, value: 24 },
      clientY: { configurable: true, value: 24 },
    });
    window.dispatchEvent(pointerMoveEvent);
    fireEvent.scroll(firstScrollArea);

    await waitFor(() => {
      const verticalOverlay = document.querySelector('[class*="overlayVertical"]') as HTMLDivElement | null;
      expect(verticalOverlay).not.toBeNull();
      expect(verticalOverlay?.className).toContain('overlayVisible');
    });

    rerender(renderOverlay('after'));
    const remountedScrollArea = setupScrollArea();
    fireEvent.scroll(remountedScrollArea);

    await waitFor(() => {
      const verticalOverlay = document.querySelector('[class*="overlayVertical"]') as HTMLDivElement | null;
      expect(verticalOverlay).not.toBeNull();
      expect(verticalOverlay?.className).toContain('overlayVisible');
    });
  });

  it('hides the idle vertical overlay when the pointer leaves the document', async () => {
    render(
      <div data-testid="hover-parent">
        <ScrollOverlay
          data-testid="scroll-area"
          hideHorizontalScrollbar
          hideScrollbarsWhenIdle
          scrollRight={false}
          verticalOverlayScope="parent"
        >
          <div>Tall content</div>
        </ScrollOverlay>
      </div>
    );

    const hoverParent = screen.getByTestId('hover-parent') as HTMLDivElement;
    const scrollArea = screen.getByTestId('scroll-area') as HTMLDivElement;
    defineElementMetric(scrollArea, 'scrollWidth', 400);
    defineElementMetric(scrollArea, 'clientWidth', 400);
    defineElementMetric(scrollArea, 'scrollHeight', 1000);
    defineElementMetric(scrollArea, 'clientHeight', 300);
    defineElementRect(scrollArea, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    defineElementRect(hoverParent, {
      top: 0,
      left: 0,
      right: 400,
      bottom: 300,
      width: 400,
      height: 300,
    });
    Object.defineProperty(scrollArea, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    const pointerMoveEvent = new Event('pointermove');
    Object.defineProperties(pointerMoveEvent, {
      clientX: { configurable: true, value: 24 },
      clientY: { configurable: true, value: 24 },
    });
    window.dispatchEvent(pointerMoveEvent);
    fireEvent.scroll(scrollArea);

    const verticalOverlay = await waitFor(() => {
      const overlay = document.querySelector('[class*="overlayVertical"]') as HTMLDivElement | null;
      expect(overlay).not.toBeNull();
      expect(overlay?.className).toContain('overlayVisible');
      return overlay as HTMLDivElement;
    });

    const pointerOutEvent = new Event('pointerout');
    Object.defineProperty(pointerOutEvent, 'relatedTarget', {
      configurable: true,
      value: null,
    });
    document.dispatchEvent(pointerOutEvent);

    await waitFor(() => {
      expect(verticalOverlay.className).toContain('overlayHiddenIdle');
    });
  });
});
