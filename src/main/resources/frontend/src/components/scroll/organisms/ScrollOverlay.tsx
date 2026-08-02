import React, { useState, useRef, useCallback, useEffect, forwardRef, useImperativeHandle, HTMLAttributes } from 'react';
import { createPortal } from 'react-dom';
import { ScrollBar, ScrollMarker } from '../molecules/ScrollBar';
import styles from './ScrollOverlay.module.css';

const SCROLLBAR_SIZE = 8;
const SIDEBAR_SCROLLBAR_SIZE = 10;
const SIDEBAR_SCROLLBAR_TRACK_MARGIN = 5;
const PIXELS_PER_LINE = 16;
const MAX_HORIZONTAL_WHEEL_STEP = 72;
let lastKnownPointerPosition: { x: number; y: number } | null = null;

interface ScrollOverlayProps extends HTMLAttributes<HTMLDivElement> {
  children: React.ReactNode;
  hidden?: boolean;
  hideHorizontalScrollbar?: boolean;
  hideScrollbarsWhenIdle?: boolean;
  hideVerticalScrollbar?: boolean;
  horizontalOverlayOffsetX?: number;
  keepScrollbarsVisible?: boolean;
  routeVerticalWheelToAncestor?: boolean;
  scrollRight?: boolean;
  verticalOverlayOffsetX?: number;
  verticalOverlayScope?: 'self' | 'parent';
  verticalScrollbarVariant?: 'default' | 'sidebar-overlay';
  verticalMarkers?: ScrollMarker[];
  onVerticalMarkerClick?: (marker: ScrollMarker) => void;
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

const isPointInsideRect = (
  x: number,
  y: number,
  rect: { top: number; left: number; right: number; bottom: number }
): boolean => (
  x >= rect.left
  && x <= rect.right
  && y >= rect.top
  && y <= rect.bottom
);

const isElementHovered = (element: HTMLElement | null): boolean => {
  if (!element) {
    return false;
  }

  try {
    return element.matches(':hover');
  } catch {
    return false;
  }
};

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
  hideVerticalScrollbar = false,
  horizontalOverlayOffsetX = 0,
  keepScrollbarsVisible = false,
  routeVerticalWheelToAncestor = false,
  scrollRight = true,
  verticalOverlayOffsetX = 0,
  verticalOverlayScope = 'self',
  verticalScrollbarVariant = 'default',
  verticalMarkers = [],
  onVerticalMarkerClick,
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
    clientWidth: 0
  });
  const [verticalOverlayRect, setVerticalOverlayRect] = useState<ContainerRect>({
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    width: 0,
    height: 0
  });
  const [horizontalHostRect, setHorizontalHostRect] = useState<ContainerRect>({
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    width: 0,
    height: 0
  });
  const [isHovered, setIsHovered] = useState(false);
  const [isVerticalScrollbarHovered, setIsVerticalScrollbarHovered] = useState(false);
  const [isPointerInsideHoverArea, setIsPointerInsideHoverArea] = useState(false);
  const [isScrollbarDragging, setIsScrollbarDragging] = useState(false);
  const isPointerInsideHoverAreaRef = useRef(false);

  useImperativeHandle(forwardedRef, () => containerRef.current as HTMLDivElement, []);

  const updatePointerInsideHoverArea = useCallback((isInside: boolean) => {
    if (isPointerInsideHoverAreaRef.current === isInside) {
      return;
    }

    isPointerInsideHoverAreaRef.current = isInside;
    setIsPointerInsideHoverArea(isInside);
  }, []);

  const getIdleHoverTarget = useCallback((): HTMLElement | null => {
    const container = containerRef.current;

    return verticalOverlayScope === 'parent'
      ? container?.parentElement ?? container
      : container;
  }, [verticalOverlayScope]);

  const updatePointerInsideHoverAreaFromPoint = useCallback((x: number, y: number) => {
    const hoverTarget = getIdleHoverTarget();
    updatePointerInsideHoverArea(hoverTarget ? isPointInsideRect(x, y, hoverTarget.getBoundingClientRect()) : false);
  }, [getIdleHoverTarget, updatePointerInsideHoverArea]);

  const updateVerticalScrollbarHoverFromPoint = useCallback((x: number, y: number) => {
    const hoverTarget = getIdleHoverTarget();

    if (!hoverTarget) {
      setIsVerticalScrollbarHovered(false);
      return;
    }

    const rect = hoverTarget.getBoundingClientRect();
    const scrollbarRight = rect.right + verticalOverlayOffsetX;
    const scrollbarSize = verticalScrollbarVariant === 'sidebar-overlay'
      ? SIDEBAR_SCROLLBAR_SIZE
      : SCROLLBAR_SIZE;
    const scrollbarLeft = scrollbarRight - scrollbarSize;
    setIsVerticalScrollbarHovered(
      x >= scrollbarLeft
      && x <= scrollbarRight
      && y >= rect.top
      && y <= rect.bottom
    );
  }, [getIdleHoverTarget, verticalOverlayOffsetX, verticalScrollbarVariant]);

  const syncPointerInsideHoverArea = useCallback(() => {
    const hoverTarget = getIdleHoverTarget();
    const isInsideLastPointerPosition = Boolean(
      hoverTarget
      && lastKnownPointerPosition
      && isPointInsideRect(lastKnownPointerPosition.x, lastKnownPointerPosition.y, hoverTarget.getBoundingClientRect())
    );

    updatePointerInsideHoverArea(isElementHovered(hoverTarget) || isInsideLastPointerPosition);
    if (lastKnownPointerPosition) {
      updateVerticalScrollbarHoverFromPoint(lastKnownPointerPosition.x, lastKnownPointerPosition.y);
    }
  }, [
    getIdleHoverTarget,
    updatePointerInsideHoverArea,
    updateVerticalScrollbarHoverFromPoint,
  ]);

  const clearPointerInsideHoverArea = useCallback(() => {
    lastKnownPointerPosition = null;
    updatePointerInsideHoverArea(false);
    setIsVerticalScrollbarHovered(false);
  }, [updatePointerInsideHoverArea]);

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

    const timer = setTimeout(() => {
      if (containerRef.current) {
        containerRef.current.scrollLeft = containerRef.current.scrollWidth;
      }
    }, 0);
    return () => clearTimeout(timer);
  }, [scrollRight]);

  const updateScrollState = useCallback((measureLayout = true) => {
    if (containerRef.current) {
      const scrollTop = containerRef.current.scrollTop;
      const horizontalHost = measureLayout
        ? getHorizontalScrollHost()
        : horizontalScrollHostRef.current ?? containerRef.current;
      const scrollLeft = horizontalHost?.scrollLeft ?? 0;

      if (!measureLayout) {
        setScrollState((current) => (
          current.scrollTop === scrollTop && current.scrollLeft === scrollLeft
            ? current
            : { ...current, scrollTop, scrollLeft }
        ));
        return;
      }

      const { scrollHeight, clientHeight } = containerRef.current;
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
      const rect = containerRef.current.getBoundingClientRect();
      const parentRect = containerRef.current.parentElement?.getBoundingClientRect();
      const hostRect = horizontalHost?.getBoundingClientRect();
      const visibleTop = parentRect ? Math.max(rect.top, parentRect.top) : rect.top;
      const visibleLeft = parentRect ? Math.max(rect.left, parentRect.left) : rect.left;
      const visibleRight = parentRect ? Math.min(rect.right, parentRect.right) : rect.right;
      const visibleBottom = parentRect ? Math.min(rect.bottom, parentRect.bottom) : rect.bottom;
      const verticalTop = verticalOverlayScope === 'parent' && parentRect ? parentRect.top : visibleTop;
      const verticalLeft = verticalOverlayScope === 'parent' && parentRect ? parentRect.left : visibleLeft;
      const verticalRight = verticalOverlayScope === 'parent' && parentRect ? parentRect.right : visibleRight;
      const verticalBottom = verticalOverlayScope === 'parent' && parentRect ? parentRect.bottom : visibleBottom;
      const hostVisibleTop = parentRect && hostRect ? Math.max(hostRect.top, parentRect.top) : (hostRect?.top ?? visibleTop);
      const hostVisibleLeft = parentRect && hostRect ? Math.max(hostRect.left, parentRect.left) : (hostRect?.left ?? visibleLeft);
      const hostVisibleRight = parentRect && hostRect ? Math.min(hostRect.right, parentRect.right) : (hostRect?.right ?? visibleRight);
      const hostVisibleBottom = parentRect && hostRect ? Math.min(hostRect.bottom, parentRect.bottom) : (hostRect?.bottom ?? visibleBottom);

      const nextVerticalOverlayRect = {
        top: verticalTop,
        left: verticalLeft,
        right: verticalRight,
        bottom: verticalBottom,
        width: Math.max(0, verticalRight - verticalLeft),
        height: Math.max(0, verticalBottom - verticalTop)
      };
      const nextHorizontalHostRect = {
        top: hostVisibleTop,
        left: hostVisibleLeft,
        right: hostVisibleRight,
        bottom: hostVisibleBottom,
        width: Math.max(0, hostVisibleRight - hostVisibleLeft),
        height: Math.max(0, hostVisibleBottom - hostVisibleTop)
      };

      setVerticalOverlayRect((current) => (
        containerRectsEqual(current, nextVerticalOverlayRect) ? current : nextVerticalOverlayRect
      ));
      setHorizontalHostRect((current) => (
        containerRectsEqual(current, nextHorizontalHostRect) ? current : nextHorizontalHostRect
      ));
    }
  }, [getHorizontalScrollHost, verticalOverlayScope]);

  const scheduleScrollStateUpdate = useCallback((measureLayout = false) => {
    layoutMeasurementPendingRef.current = layoutMeasurementPendingRef.current || measureLayout;

    if (frameRef.current !== null) {
      return;
    }

    frameRef.current = requestAnimationFrame(() => {
      frameRef.current = null;
      const shouldMeasureLayout = layoutMeasurementPendingRef.current;
      layoutMeasurementPendingRef.current = false;
      updateScrollState(shouldMeasureLayout);
    });
  }, [updateScrollState]);

  const cancelHorizontalWheelAnimation = useCallback(() => {
    if (horizontalWheelFrameRef.current !== null) {
      cancelAnimationFrame(horizontalWheelFrameRef.current);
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

    const step = () => {
      const host = horizontalWheelHostRef.current;

      if (!host) {
        horizontalWheelFrameRef.current = null;
        horizontalWheelHostRef.current = null;
        return;
      }

      const delta = horizontalWheelDeltaRef.current;
      horizontalWheelDeltaRef.current = 0;
      horizontalWheelFrameRef.current = null;
      horizontalWheelHostRef.current = null;
      host.scrollLeft += delta;
      scheduleScrollStateUpdate();
    };

    horizontalWheelFrameRef.current = requestAnimationFrame(step);
  }, [cancelHorizontalWheelAnimation, scheduleScrollStateUpdate]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    const horizontalHost = getHorizontalScrollHost();

    horizontalScrollHostRef.current = horizontalHost;
    const rafId = requestAnimationFrame(() => updateScrollState(true));

    const handleScroll = () => scheduleScrollStateUpdate(false);
    const handleCapturedScroll = (event: Event) => {
      if (event.target === container) {
        return;
      }
      scheduleScrollStateUpdate(true);
    };
    const handleResize = () => scheduleScrollStateUpdate(true);
    const resizeObserver = new ResizeObserver(handleResize);
    const observeScrollableContent = () => {
      resizeObserver.observe(container);
      Array.from(container.children).forEach(child => {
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
      cancelAnimationFrame(rafId);
      container.removeEventListener('scroll', handleScroll);
      if (horizontalHost && horizontalHost !== container) {
        horizontalHost.removeEventListener('scroll', handleScroll);
      }
      window.removeEventListener('scroll', handleCapturedScroll, true);
      window.removeEventListener('resize', handleResize);
      resizeObserver.disconnect();
      mutationObserver.disconnect();
      if (frameRef.current !== null) {
        cancelAnimationFrame(frameRef.current);
        frameRef.current = null;
      }
      layoutMeasurementPendingRef.current = false;
      horizontalScrollHostRef.current = null;
      cancelHorizontalWheelAnimation();
    };
  }, [updateScrollState, scheduleScrollStateUpdate, getHorizontalScrollHost, cancelHorizontalWheelAnimation]);

  useEffect(() => {
    if (!hideScrollbarsWhenIdle) {
      updatePointerInsideHoverArea(false);
      return undefined;
    }

    const handlePointerMove = (event: PointerEvent) => {
      lastKnownPointerPosition = { x: event.clientX, y: event.clientY };
      updatePointerInsideHoverAreaFromPoint(event.clientX, event.clientY);
      updateVerticalScrollbarHoverFromPoint(event.clientX, event.clientY);
    };
    const handlePointerDown = (event: PointerEvent) => {
      lastKnownPointerPosition = { x: event.clientX, y: event.clientY };
      updatePointerInsideHoverAreaFromPoint(event.clientX, event.clientY);
      updateVerticalScrollbarHoverFromPoint(event.clientX, event.clientY);
    };
    const handlePointerLeave = () => {
      clearPointerInsideHoverArea();
    };
    const handlePointerExitDocument = (event: PointerEvent | MouseEvent) => {
      if (event.relatedTarget !== null) {
        return;
      }

      clearPointerInsideHoverArea();
    };
    const handleVisibilityChange = () => {
      if (document.visibilityState !== 'visible') {
        clearPointerInsideHoverArea();
      }
    };
    const frameId = requestAnimationFrame(syncPointerInsideHoverArea);

    window.addEventListener('pointermove', handlePointerMove, { passive: true });
    window.addEventListener('pointerdown', handlePointerDown, { passive: true });
    window.addEventListener('pointerleave', handlePointerLeave);
    window.addEventListener('blur', handlePointerLeave);
    document.addEventListener('pointerout', handlePointerExitDocument);
    document.addEventListener('mouseout', handlePointerExitDocument);
    document.addEventListener('visibilitychange', handleVisibilityChange);

    return () => {
      cancelAnimationFrame(frameId);
      window.removeEventListener('pointermove', handlePointerMove);
      window.removeEventListener('pointerdown', handlePointerDown);
      window.removeEventListener('pointerleave', handlePointerLeave);
      window.removeEventListener('blur', handlePointerLeave);
      document.removeEventListener('pointerout', handlePointerExitDocument);
      document.removeEventListener('mouseout', handlePointerExitDocument);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [
    clearPointerInsideHoverArea,
    hideScrollbarsWhenIdle,
    syncPointerInsideHoverArea,
    updatePointerInsideHoverAreaFromPoint,
    updateVerticalScrollbarHoverFromPoint,
  ]);

  useEffect(() => {
    if (!hideScrollbarsWhenIdle) {
      return undefined;
    }

    const frameId = requestAnimationFrame(syncPointerInsideHoverArea);
    return () => cancelAnimationFrame(frameId);
  }, [
    hideScrollbarsWhenIdle,
    scrollState.clientHeight,
    scrollState.scrollHeight,
    syncPointerInsideHoverArea,
    verticalOverlayRect.bottom,
    verticalOverlayRect.top,
  ]);

  const handleScroll = useCallback((scrollTop: number) => {
    if (containerRef.current) {
      containerRef.current.scrollTop = scrollTop;
      updateScrollState(false);
    }
  }, [updateScrollState]);

  const handleVerticalMarkerClick = useCallback((marker: ScrollMarker) => {
    if (onVerticalMarkerClick) {
      onVerticalMarkerClick(marker);
      scheduleScrollStateUpdate();
      return;
    }

    handleScroll(marker.scrollTop);
  }, [handleScroll, onVerticalMarkerClick, scheduleScrollStateUpdate]);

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
      containerRef.current?.clientWidth ?? window.innerWidth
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

    const horizontalIntent = Math.abs(event.deltaX) > Math.abs(event.deltaY);
    if (horizontalIntent) {
      return false;
    }

    if (event.deltaY === 0) {
      return false;
    }

    const delta = normalizeWheelDeltaValue(
      event.deltaY,
      event.deltaMode,
      containerRef.current?.clientHeight ?? window.innerHeight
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
      if (routeVerticalWheel(event)) {
        onWheel?.(event);
        return;
      }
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
  }, [getHorizontalScrollHost, normalizeWheelDelta, onWheel, routeVerticalWheel, scheduleHorizontalWheelScroll]);

  const handleVerticalOverlayWheel = useCallback((event: React.WheelEvent<HTMLDivElement>) => {
    const container = containerRef.current;
    if (!container) {
      onWheel?.(event);
      return;
    }

    const delta = normalizeWheelDeltaValue(event.deltaY, event.deltaMode, container.clientHeight);
    if (delta === 0) {
      onWheel?.(event);
      return;
    }

    const maxScrollTop = container.scrollHeight - container.clientHeight;
    const nextScrollTop = Math.max(0, Math.min(container.scrollTop + delta, maxScrollTop));
    if (nextScrollTop === container.scrollTop) {
      onWheel?.(event);
      return;
    }

    event.preventDefault();
    event.stopPropagation();
    container.scrollTop = nextScrollTop;
    scheduleScrollStateUpdate();
    onWheel?.(event);
  }, [onWheel, scheduleScrollStateUpdate]);

  const hasScroll = scrollState.scrollHeight > scrollState.clientHeight;
  const hasHorizontalScroll = scrollState.scrollWidth > scrollState.clientWidth;
  const isHoverActive = hideScrollbarsWhenIdle ? isPointerInsideHoverArea : isHovered;
  const isOverlayActive = keepScrollbarsVisible || isHoverActive || isScrollbarDragging;
  const overlayStateClass = isOverlayActive
    ? styles.overlayVisible
    : hideScrollbarsWhenIdle
      ? styles.overlayHiddenIdle
      : styles.overlayIdle;
  const horizontalOverlayWidth = Math.max(0, horizontalHostRect.width - horizontalOverlayOffsetX);
  const verticalScrollbarSize = verticalScrollbarVariant === 'sidebar-overlay'
    ? SIDEBAR_SCROLLBAR_SIZE
    : SCROLLBAR_SIZE;
  const verticalTrackSize = Math.max(
    0,
    verticalOverlayRect.height - (
      verticalScrollbarVariant === 'sidebar-overlay'
        ? SIDEBAR_SCROLLBAR_TRACK_MARGIN * 2
        : 0
    )
  );
  const overlayLayer = (
    <>
      {isScrollbarDragging && (
        <div
          aria-hidden="true"
          className={styles.dragInteractionShield}
          data-scrollbar-interaction-shield="true"
        />
      )}

      {!hidden && !hideVerticalScrollbar && hasScroll && (
        <div
          className={`${styles.overlay} ${styles.overlayVertical} ${overlayStateClass}`}
          onMouseEnter={() => {
            setIsHovered(true);
            setIsVerticalScrollbarHovered(true);
          }}
          onMouseLeave={() => {
            setIsHovered(false);
            setIsVerticalScrollbarHovered(false);
          }}
          onWheel={handleVerticalOverlayWheel}
          style={{
            top: verticalOverlayRect.top,
            left: verticalOverlayRect.right - verticalScrollbarSize + verticalOverlayOffsetX,
            height: verticalOverlayRect.height,
          }}
          role="none"
          data-orientation="vertical"
          data-state={isOverlayActive ? 'visible' : 'hidden'}
          data-scrollbar-dragging={isScrollbarDragging ? 'true' : undefined}
          data-scrollbar-emphasis={isVerticalScrollbarHovered || isScrollbarDragging ? 'thick' : 'thin'}
          data-scrollbar-variant={verticalScrollbarVariant}
        >
          <ScrollBar
            scrollTop={scrollState.scrollTop}
            scrollHeight={scrollState.scrollHeight}
            containerHeight={scrollState.clientHeight}
            trackSize={verticalTrackSize}
            markers={verticalMarkers}
            onScroll={handleScroll}
            onDragChange={setIsScrollbarDragging}
            onMarkerClick={handleVerticalMarkerClick}
          />
        </div>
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
      onWheel={handleWheel}
    >
      {children}
      {typeof document !== 'undefined' ? createPortal(overlayLayer, document.body) : null}
    </div>
  );
});
