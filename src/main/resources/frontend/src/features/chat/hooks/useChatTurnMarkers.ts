import { RefObject, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Message } from '../../../types';
import { ScrollMarker } from '../../../components/scroll/molecules/ScrollBar';

const TURN_SCROLL_PADDING = 24;
const TURN_NAVIGATION_THRESHOLD = 4;
const ACTIVE_VIEWPORT_ANCHOR = 0.28;
const PREVIEW_LIMIT = 96;
type TurnDirection = 'previous' | 'next';

interface TurnNavigationState {
  canScrollToPreviousTurn: boolean;
  canScrollToNextTurn: boolean;
}

const clamp = (value: number, min: number, max: number) => Math.max(min, Math.min(value, max));

const normalizePreview = (text: string): string => {
  const normalized = text.replace(/\s+/g, ' ').trim();

  if (!normalized) {
    return 'Пустое сообщение';
  }

  if (normalized.length <= PREVIEW_LIMIT) {
    return normalized;
  }

  return `${normalized.slice(0, PREVIEW_LIMIT - 1)}…`;
};

const markersAreEqual = (previous: ScrollMarker[], next: ScrollMarker[]) => {
  if (previous.length !== next.length) {
    return false;
  }

  return previous.every((marker, index) => {
    const nextMarker = next[index];
    return marker.id === nextMarker.id
      && marker.label === nextMarker.label
      && marker.active === nextMarker.active
      && Math.abs(marker.scrollTop - nextMarker.scrollTop) < 1;
  });
};

const turnNavigationStatesAreEqual = (
  previous: TurnNavigationState,
  next: TurnNavigationState
) => previous.canScrollToPreviousTurn === next.canScrollToPreviousTurn
  && previous.canScrollToNextTurn === next.canScrollToNextTurn;

const getTurnNavigationState = (
  markers: ScrollMarker[],
  scrollTop: number
): TurnNavigationState => ({
  canScrollToPreviousTurn: markers.some(marker => marker.scrollTop < scrollTop - TURN_NAVIGATION_THRESHOLD),
  canScrollToNextTurn: markers.some(marker => marker.scrollTop > scrollTop + TURN_NAVIGATION_THRESHOLD)
});

const getAdjacentTurnMarker = (
  markers: ScrollMarker[],
  scrollTop: number,
  direction: TurnDirection
) => {
  if (direction === 'previous') {
    for (let index = markers.length - 1; index >= 0; index -= 1) {
      const marker = markers[index];

      if (marker.scrollTop < scrollTop - TURN_NAVIGATION_THRESHOLD) {
        return marker;
      }
    }

    return undefined;
  }

  return markers.find(marker => marker.scrollTop > scrollTop + TURN_NAVIGATION_THRESHOLD);
};

export const useChatTurnMarkers = (
  messages: Message[],
  containerRef: RefObject<HTMLDivElement>
) => {
  const messageNodesRef = useRef<Map<string, HTMLDivElement>>(new Map());
  const frameRef = useRef<number | null>(null);
  const [markers, setMarkers] = useState<ScrollMarker[]>([]);
  const [navigationState, setNavigationState] = useState<TurnNavigationState>({
    canScrollToPreviousTurn: false,
    canScrollToNextTurn: false
  });

  const userMessages = useMemo(
    () => messages.filter(message => message.type === 'user'),
    [messages]
  );

  const userMessageIds = useMemo(
    () => userMessages.map(message => message.id).join('|'),
    [userMessages]
  );

  const measureMarkers = useCallback(() => {
    const container = containerRef.current;

    if (!container || userMessages.length === 0) {
      setMarkers(previous => previous.length === 0 ? previous : []);
      setNavigationState(previous => {
        const next = { canScrollToPreviousTurn: false, canScrollToNextTurn: false };
        return turnNavigationStatesAreEqual(previous, next) ? previous : next;
      });
      return;
    }

    const maxScrollTop = Math.max(0, container.scrollHeight - container.clientHeight);
    const containerRect = container.getBoundingClientRect();
    const viewportAnchor = container.scrollTop + container.clientHeight * ACTIVE_VIEWPORT_ANCHOR;

    const measured = userMessages
      .map(message => {
        const node = messageNodesRef.current.get(message.id);

        if (!node) {
          return null;
        }

        const rect = node.getBoundingClientRect();
        const contentTop = rect.top - containerRect.top + container.scrollTop;
        const scrollTop = clamp(contentTop - TURN_SCROLL_PADDING, 0, maxScrollTop);
        const label = normalizePreview(message.text);

        return {
          id: message.id,
          label,
          scrollTop,
          contentTop
        };
      })
      .filter((marker): marker is ScrollMarker & { contentTop: number } => marker !== null);

    if (measured.length === 0) {
      setMarkers(previous => previous.length === 0 ? previous : []);
      setNavigationState(previous => {
        const next = { canScrollToPreviousTurn: false, canScrollToNextTurn: false };
        return turnNavigationStatesAreEqual(previous, next) ? previous : next;
      });
      return;
    }

    const activeMarker = measured.reduce((best, marker) => {
      const currentDistance = Math.abs(marker.contentTop - viewportAnchor);
      const bestDistance = Math.abs(best.contentTop - viewportAnchor);
      return currentDistance < bestDistance ? marker : best;
    }, measured[0]);

    const nextMarkers = measured.map(({ contentTop, ...marker }) => ({
      ...marker,
      active: marker.id === activeMarker.id
    }));
    const nextNavigationState = getTurnNavigationState(nextMarkers, container.scrollTop);

    setMarkers(previous => markersAreEqual(previous, nextMarkers) ? previous : nextMarkers);
    setNavigationState(previous => (
      turnNavigationStatesAreEqual(previous, nextNavigationState) ? previous : nextNavigationState
    ));
  }, [containerRef, userMessages]);

  const scheduleMeasure = useCallback(() => {
    if (frameRef.current !== null) {
      return;
    }

    frameRef.current = requestAnimationFrame(() => {
      frameRef.current = null;
      measureMarkers();
    });
  }, [measureMarkers]);

  useLayoutEffect(() => {
    scheduleMeasure();
  }, [scheduleMeasure, userMessageIds]);

  useEffect(() => {
    const container = containerRef.current;

    if (!container) {
      return undefined;
    }

    const resizeObserver = typeof ResizeObserver === 'undefined'
      ? null
      : new ResizeObserver(scheduleMeasure);

    resizeObserver?.observe(container);
    messageNodesRef.current.forEach(node => resizeObserver?.observe(node));

    container.addEventListener('scroll', scheduleMeasure, { passive: true });
    window.addEventListener('resize', scheduleMeasure);
    scheduleMeasure();

    return () => {
      container.removeEventListener('scroll', scheduleMeasure);
      window.removeEventListener('resize', scheduleMeasure);
      resizeObserver?.disconnect();

      if (frameRef.current !== null) {
        cancelAnimationFrame(frameRef.current);
        frameRef.current = null;
      }
    };
  }, [containerRef, scheduleMeasure, userMessageIds]);

  const registerMessageNode = useCallback((messageId: string, node: HTMLDivElement | null) => {
    if (node) {
      messageNodesRef.current.set(messageId, node);
    } else {
      messageNodesRef.current.delete(messageId);
    }
  }, []);

  const scrollToTurnMarker = useCallback((marker: ScrollMarker, behavior: ScrollBehavior = 'smooth') => {
    const container = containerRef.current;

    if (!container) {
      return;
    }

    container.scrollTo({
      top: marker.scrollTop,
      behavior
    });
  }, [containerRef]);

  const scrollToAdjacentTurnMarker = useCallback((direction: TurnDirection) => {
    const container = containerRef.current;

    if (!container) {
      return;
    }

    const targetMarker = getAdjacentTurnMarker(markers, container.scrollTop, direction);

    if (!targetMarker) {
      return;
    }

    scrollToTurnMarker(targetMarker, 'auto');
  }, [containerRef, markers, scrollToTurnMarker]);

  return {
    markers,
    registerMessageNode,
    scrollToTurnMarker,
    scrollToAdjacentTurnMarker,
    canScrollToPreviousTurn: navigationState.canScrollToPreviousTurn,
    canScrollToNextTurn: navigationState.canScrollToNextTurn
  };
};
