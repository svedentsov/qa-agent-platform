import React, {
  forwardRef,
  useCallback,
  useEffect,
  useImperativeHandle,
  useRef,
  useState,
  type HTMLAttributes,
} from 'react';
import { createPortal } from 'react-dom';
import { ScrollBar } from '../molecules/ScrollBar';
import styles from './ScrollOverlay.module.css';

const SCROLLBAR_SIZE = 8;
const PIXELS_PER_LINE = 16;
const MAX_HORIZONTAL_WHEEL_STEP = 72;

interface ScrollOverlayProps extends HTMLAttributes<HTMLDivElement> {
  children: React.ReactNode;
  hidden?: boolean;
  hideHorizontalScrollbar?: boolean;
  hideScrollbarsWhenIdle?: boolean;
  horizontalOverlayOffsetX?: number;
  keepScrollbarsVisible?: boolean;
  routeVerticalWheelToAncestor?: boolean;
  scrollRight?: boolean;
}

interface ScrollState {
  scrollTop: number;
  scrollLeft: number;
  scrollHeight: number;
  scrollWidth: number;
  clientHeight: number;
  clientWidth: number;
}

interface ContainerRect {
  top: number;
  left: number;
  right: number;
  bottom: number;
  width: number;
  height: number;
}

const scrollStatesEqual = (current: ScrollState, next: ScrollState): boolean => (
  current.scrollTop === next.scrollTop
  && current.scrollLeft === next.scrollLeft
  && current.scrollHeight === next.scrollHeight
  && current.scrollWidth === next.scrollWidth
  && current.clientHeight === next.clientHeight
  && current.clientWidth === next.clientWidth
);

const containerRectsEqual = (current: ContainerRect, next: ContainerRect): boolean => (
  current.top === next.top
  && current.left === next.left
  && current.right === next.right
  && current.bottom === next.bottom
  && current.width === next.width
  && current.height === next.height
);

const normalizeWheelDeltaValue = (delta: number, deltaMode: number, pageSize: number): number => {
  if (deltaMode === 1) {
    return delta * PIXELS_PER_LINE;
  }

  if (deltaMode === 2) {
    return delta * pageSize;
  }

  return delta;
};

const canScrollVertically = (element: HTMLElement): boolean => {
  const overflowY = window.getComputedStyle(element).overflowY;
  return /(auto|scroll|overlay)/.test(overflowY) && element.scrollHeight - element.clientHeight > 1;
};

const getNearestVerticalScrollHost = (element: HTMLElement | null): HTMLElement | null => {
  let current = element?.parentElement ?? null;

  while (current && current !== document.body) {
    if (canScrollVertically(current)) {
      return current;
    }
    current = current.parentElement;
  }

  return document.scrollingElement instanceof HTMLElement ? document.scrollingElement : null;
};

const scrollNearestVerticalAncestor = (element: HTMLElement | null, delta: number) => {
  const verticalHost = getNearestVerticalScrollHost(element);

  if (verticalHost) {
    verticalHost.scrollTop += delta;
    return;
  }

  window.scrollBy({ top: delta, behavior: 'auto' });
};

export const ScrollOverlay = forwardRef<HTMLDivElement, ScrollOverlayProps>(({
  children,
  className = '',
  hidden = false,
  hideHorizontalScrollbar = false,
  hideScrollbarsWhenIdle = false,
  horizontalOverlayOffsetX = 0,
  keepScrollbarsVisible = false,
  routeVerticalWheelToAncestor = false,
  scrollRight = true,
  onWheel,
  ...props
}, forwardedRef) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const frameRef = useRef<number | null>(null);
  const layoutMeasurementPendingRef = useRef(false);
  const horizontalScrollHostRef = useRef<HTMLElement | null>(null);
  const horizontalWheelFrameRef = useRef<number | null>(null);
  const horizontalWheelDeltaRef = useRef(0);
  const horizontalWheelHostRef = useRef<HTMLElement | null>(null);
  const [scrollState, setScrollState] = useState<ScrollState>({
    scrollTop: 0,
    scrollLeft: 0,
    scrollHeight: 1,
    scrollWidth: 1,
    clientHeight: 0,
    clientWidth: 0,
  });
  const [horizontalHostRect, setHorizontalHostRect] = useState<ContainerRect>({
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    width: 0,
    height: 0,
  });
  const [isHovered, setIsHovered] = useState(false);
  const [isScrollbarDragging, setIsScrollbarDragging] = useState(false);

  useImperativeHandle(forwardedRef, () => containerRef.current as HTMLDivElement, []);

  const getHorizontalScrollHost = useCallback((): HTMLElement | null => {
    if (!containerRef.current) return null;

    const parent = containerRef.current.parentElement as HTMLElement | null;
    if (parent && parent.scrollWidth > parent.clientWidth) {
      return parent;
    }

    return containerRef.current;
  }, []);

  useEffect(() => {
    if (!scrollRight) {
      return undefined;
    }

    const timer = window.setTimeout(() => {
      if (containerRef.current) {
        containerRef.current.scrollLeft = containerRef.current.scrollWidth;
      }
    }, 0);
    return () => window.clearTimeout(timer);
  }, [scrollRight]);

  const updateScrollState = useCallback((measureLayout = true) => {
    const container = containerRef.current;
    if (!container) return;

    const scrollTop = container.scrollTop;
    const horizontalHost = measureLayout
      ? getHorizontalScrollHost()
      : horizontalScrollHostRef.current ?? container;
    const scrollLeft = horizontalHost?.scrollLeft ?? 0;

    if (!measureLayout) {
      setScrollState((current) => (
        current.scrollTop === scrollTop && current.scrollLeft === scrollLeft
          ? current
          : { ...current, scrollTop, scrollLeft }
      ));
      return;
    }

    const { scrollHeight, clientHeight } = container;
    const scrollWidth = horizontalHost?.scrollWidth ?? 1;
    const clientWidth = horizontalHost?.clientWidth ?? 0;
    const nextScrollState = {
      scrollTop,
      scrollLeft,
      scrollHeight,
      scrollWidth,
      clientHeight,
      clientWidth,
    };

    setScrollState((current) => (
      scrollStatesEqual(current, nextScrollState) ? current : nextScrollState
    ));

    horizontalScrollHostRef.current = horizontalHost;
    const containerRect = container.getBoundingClientRect();
    const parentRect = container.parentElement?.getBoundingClientRect();
    const hostRect = horizontalHost?.getBoundingClientRect();
    const visibleTop = parentRect && hostRect
      ? Math.max(hostRect.top, parentRect.top)
      : (hostRect?.top ?? containerRect.top);
    const visibleLeft = parentRect && hostRect
      ? Math.max(hostRect.left, parentRect.left)
      : (hostRect?.left ?? containerRect.left);
    const visibleRight = parentRect && hostRect
      ? Math.min(hostRect.right, parentRect.right)
      : (hostRect?.right ?? containerRect.right);
    const visibleBottom = parentRect && hostRect
      ? Math.min(hostRect.bottom, parentRect.bottom)
      : (hostRect?.bottom ?? containerRect.bottom);
    const nextHorizontalHostRect = {
      top: visibleTop,
      left: visibleLeft,
      right: visibleRight,
      bottom: visibleBottom,
      width: Math.max(0, visibleRight - visibleLeft),
      height: Math.max(0, visibleBottom - visibleTop),
    };

    setHorizontalHostRect((current) => (
      containerRectsEqual(current, nextHorizontalHostRect) ? current : nextHorizontalHostRect
    ));
  }, [getHorizontalScrollHost]);

  const scheduleScrollStateUpdate = useCallback((measureLayout = false) => {
    layoutMeasurementPendingRef.current = layoutMeasurementPendingRef.current || measureLayout;

    if (frameRef.current !== null) {
      return;
    }

    frameRef.current = window.requestAnimationFrame(() => {
      frameRef.current = null;
      const shouldMeasureLayout = layoutMeasurementPendingRef.current;
      layoutMeasurementPendingRef.current = false;
      updateScrollState(shouldMeasureLayout);
    });
  }, [updateScrollState]);

  const cancelHorizontalWheelAnimation = useCallback(() => {
    if (horizontalWheelFrameRef.current !== null) {
      window.cancelAnimationFrame(horizontalWheelFrameRef.current);
      horizontalWheelFrameRef.current = null;
    }
    horizontalWheelDeltaRef.current = 0;
    horizontalWheelHostRef.current = null;
  }, []);

  const scheduleHorizontalWheelScroll = useCallback((horizontalHost: HTMLElement) => {
    if (horizontalWheelHostRef.current && horizontalWheelHostRef.current !== horizontalHost) {
      cancelHorizontalWheelAnimation();
    }

    horizontalWheelHostRef.current = horizontalHost;

    if (horizontalWheelFrameRef.current !== null) {
      return;
    }

    horizontalWheelFrameRef.current = window.requestAnimationFrame(() => {
      const host = horizontalWheelHostRef.current;
      const delta = horizontalWheelDeltaRef.current;

      horizontalWheelFrameRef.current = null;
      horizontalWheelHostRef.current = null;
      horizontalWheelDeltaRef.current = 0;

      if (!host) return;
      host.scrollLeft += delta;
      scheduleScrollStateUpdate();
    });
  }, [cancelHorizontalWheelAnimation, scheduleScrollStateUpdate]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return undefined;
    const horizontalHost = getHorizontalScrollHost();

    horizontalScrollHostRef.current = horizontalHost;
    const frameId = window.requestAnimationFrame(() => updateScrollState(true));
    const handleScroll = () => scheduleScrollStateUpdate(false);
    const handleCapturedScroll = (event: Event) => {
      if (event.target !== container) {
        scheduleScrollStateUpdate(true);
      }
    };
    const handleResize = () => scheduleScrollStateUpdate(true);
    const resizeObserver = new ResizeObserver(handleResize);
    const observeScrollableContent = () => {
      resizeObserver.observe(container);
      Array.from(container.children).forEach((child) => {
        if (child instanceof Element) {
          resizeObserver.observe(child);
        }
      });
    };
    const mutationObserver = new MutationObserver(() => {
      observeScrollableContent();
      scheduleScrollStateUpdate(true);
    });

    observeScrollableContent();
    mutationObserver.observe(container, { childList: true });
    container.addEventListener('scroll', handleScroll, { passive: true });
    if (horizontalHost && horizontalHost !== container) {
      horizontalHost.addEventListener('scroll', handleScroll, { passive: true });
    }
    window.addEventListener('scroll', handleCapturedScroll, true);
    window.addEventListener('resize', handleResize);

    return () => {
      window.cancelAnimationFrame(frameId);
      container.removeEventListener('scroll', handleScroll);
      if (horizontalHost && horizontalHost !== container) {
        horizontalHost.removeEventListener('scroll', handleScroll);
      }
      window.removeEventListener('scroll', handleCapturedScroll, true);
      window.removeEventListener('resize', handleResize);
      resizeObserver.disconnect();
      mutationObserver.disconnect();
      if (frameRef.current !== null) {
        window.cancelAnimationFrame(frameRef.current);
        frameRef.current = null;
      }
      layoutMeasurementPendingRef.current = false;
      horizontalScrollHostRef.current = null;
      cancelHorizontalWheelAnimation();
    };
  }, [
    cancelHorizontalWheelAnimation,
    getHorizontalScrollHost,
    scheduleScrollStateUpdate,
    updateScrollState,
  ]);

  const handleHorizontalScroll = useCallback((scrollLeft: number) => {
    const horizontalHost = getHorizontalScrollHost();
    if (horizontalHost) {
      cancelHorizontalWheelAnimation();
      horizontalHost.scrollLeft = scrollLeft;
      updateScrollState(false);
    }
  }, [cancelHorizontalWheelAnimation, getHorizontalScrollHost, updateScrollState]);

  const normalizeWheelDelta = useCallback((event: React.WheelEvent<HTMLDivElement>) => {
    const baseDelta = event.shiftKey && Math.abs(event.deltaY) > 0
      ? event.deltaY
      : (Math.abs(event.deltaX) > Math.abs(event.deltaY) ? event.deltaX : event.deltaY);

    return normalizeWheelDeltaValue(
      baseDelta,
      event.deltaMode,
      containerRef.current?.clientWidth ?? window.innerWidth,
    );
  }, []);

  const routeVerticalWheel = useCallback((event: React.WheelEvent<HTMLDivElement>) => {
    if (!routeVerticalWheelToAncestor) {
      return false;
    }

    const horizontalHost = getHorizontalScrollHost();
    if (!horizontalHost || horizontalHost.scrollWidth <= horizontalHost.clientWidth) {
      return false;
    }

    if (Math.abs(event.deltaX) > Math.abs(event.deltaY) || event.deltaY === 0) {
      return false;
    }

    const delta = normalizeWheelDeltaValue(
      event.deltaY,
      event.deltaMode,
      containerRef.current?.clientHeight ?? window.innerHeight,
    );
    if (delta === 0) {
      return false;
    }

    event.preventDefault();
    event.stopPropagation();
    scrollNearestVerticalAncestor(containerRef.current, delta);
    scheduleScrollStateUpdate();
    return true;
  }, [getHorizontalScrollHost, routeVerticalWheelToAncestor, scheduleScrollStateUpdate]);

  const handleWheel = useCallback((event: React.WheelEvent<HTMLDivElement>) => {
    if (!event.shiftKey) {
      routeVerticalWheel(event);
      onWheel?.(event);
      return;
    }

    const horizontalHost = getHorizontalScrollHost();
    if (!horizontalHost || horizontalHost.scrollWidth <= horizontalHost.clientWidth) {
      onWheel?.(event);
      return;
    }

    const delta = normalizeWheelDelta(event);
    if (delta === 0) {
      onWheel?.(event);
      return;
    }

    const clampedDelta = Math.sign(delta) * Math.min(Math.abs(delta), MAX_HORIZONTAL_WHEEL_STEP);
    const maxScrollLeft = horizontalHost.scrollWidth - horizontalHost.clientWidth;
    const queuedDelta = horizontalWheelHostRef.current === horizontalHost ? horizontalWheelDeltaRef.current : 0;
    const baseScrollLeft = horizontalHost.scrollLeft + queuedDelta;
    const nextScrollLeft = Math.max(0, Math.min(baseScrollLeft + clampedDelta, maxScrollLeft));
    const nextDelta = nextScrollLeft - horizontalHost.scrollLeft;
    if (nextDelta === 0) {
      onWheel?.(event);
      return;
    }

    event.preventDefault();
    horizontalWheelDeltaRef.current = nextDelta;
    scheduleHorizontalWheelScroll(horizontalHost);
    onWheel?.(event);
  }, [
    getHorizontalScrollHost,
    normalizeWheelDelta,
    onWheel,
    routeVerticalWheel,
    scheduleHorizontalWheelScroll,
  ]);

  const hasVerticalScroll = scrollState.scrollHeight > scrollState.clientHeight;
  const hasHorizontalScroll = scrollState.scrollWidth > scrollState.clientWidth;
  const isOverlayActive = keepScrollbarsVisible || isHovered || isScrollbarDragging;
  const overlayStateClass = isOverlayActive
    ? styles.overlayVisible
    : hideScrollbarsWhenIdle
      ? styles.overlayHiddenIdle
      : styles.overlayIdle;
  const horizontalOverlayWidth = Math.max(0, horizontalHostRect.width - horizontalOverlayOffsetX);
  const overlayLayer = (
    <>
      {isScrollbarDragging && (
        <div
          aria-hidden="true"
          className={styles.dragInteractionShield}
          data-scrollbar-interaction-shield="true"
        />
      )}

      {!hidden && !hideHorizontalScrollbar && hasHorizontalScroll && (
        <div
          className={`${styles.overlay} ${styles.overlayHorizontal} ${overlayStateClass}`}
          onMouseEnter={() => setIsHovered(true)}
          onMouseLeave={() => setIsHovered(false)}
          style={{
            top: horizontalHostRect.bottom - SCROLLBAR_SIZE,
            left: horizontalHostRect.left + horizontalOverlayOffsetX,
            width: horizontalOverlayWidth,
          }}
          role="none"
          data-orientation="horizontal"
          data-state={isOverlayActive ? 'visible' : 'hidden'}
          data-scrollbar-dragging={isScrollbarDragging ? 'true' : undefined}
        >
          <ScrollBar
            orientation="horizontal"
            scrollTop={scrollState.scrollLeft}
            scrollHeight={scrollState.scrollWidth}
            containerHeight={scrollState.clientWidth}
            trackSize={horizontalOverlayWidth}
            onScroll={handleHorizontalScroll}
            onDragChange={setIsScrollbarDragging}
          />
        </div>
      )}
    </>
  );

  return (
    <div
      ref={containerRef}
      className={`${styles.container} ${className}`}
      onMouseEnter={() => setIsHovered(true)}
      onMouseLeave={() => setIsHovered(false)}
      {...props}
      data-native-scrollbar-appearance="compact"
      data-native-vertical-scrollbar="true"
      tabIndex={hasVerticalScroll || hasHorizontalScroll ? (props.tabIndex ?? 0) : props.tabIndex}
      onWheel={handleWheel}
    >
      {children}
      {typeof document !== 'undefined' ? createPortal(overlayLayer, document.body) : null}
    </div>
  );
});

ScrollOverlay.displayName = 'ScrollOverlay';
