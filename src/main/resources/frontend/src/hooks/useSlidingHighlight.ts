import { useState, useLayoutEffect, RefObject, useCallback, useRef, DependencyList } from 'react';

interface HighlightStyle {
  transform: string;
  width?: string;
  height?: string;
  opacity: number;
  transition?: string;
}

interface SlidingHighlightOptions {
  direction?: 'horizontal' | 'vertical';
  cacheKey?: string;
  animate?: boolean;
  /** Анимировать первое перемещение из сохранённой позиции после повторного монтажа. */
  animateFromCachedPosition?: boolean;
  /** Измерять весь интерактивный элемент или только его визуальный контент. */
  measurement?: 'border-box' | 'content-box';
}

type MeasuredHighlightStyle = Omit<HighlightStyle, 'transition'>;

const HIGHLIGHT_TRANSITION =
  'transform 0.3s cubic-bezier(0.4, 0, 0.2, 1), width 0.3s cubic-bezier(0.4, 0, 0.2, 1), height 0.3s cubic-bezier(0.4, 0, 0.2, 1), opacity 0.2s ease';

const cachedHighlightStyles = new Map<string, MeasuredHighlightStyle>();

const escapeHighlightId = (value: string) => {
  return value.replace(/\\/g, '\\\\').replace(/"/g, '\\"');
};

const cssPixels = (value: string): number => {
  const parsed = Number.parseFloat(value);
  return Number.isFinite(parsed) ? parsed : 0;
};

const scheduleAfterNextPaint = (callback: () => void) => {
  if (typeof window === 'undefined') {
    callback();
    return () => {};
  }

  let cancelled = false;
  let firstFrame = 0;
  let secondFrame = 0;
  const fallback = window.setTimeout(() => {
    if (!cancelled) {
      cancelled = true;
      callback();
    }
  }, 80);

  const run = () => {
    if (cancelled) {
      return;
    }
    cancelled = true;
    window.clearTimeout(fallback);
    callback();
  };

  if (typeof window.requestAnimationFrame !== 'function') {
    window.clearTimeout(fallback);
    const timeout = window.setTimeout(run, 0);
    return () => {
      cancelled = true;
      window.clearTimeout(timeout);
    };
  }

  firstFrame = window.requestAnimationFrame(() => {
    secondFrame = window.requestAnimationFrame(run);
  });

  return () => {
    cancelled = true;
    window.clearTimeout(fallback);
    window.cancelAnimationFrame(firstFrame);
    window.cancelAnimationFrame(secondFrame);
  };
};

export function useSlidingHighlight(
  containerRef: RefObject<HTMLElement>,
  activeItemId: string | null,
  options: SlidingHighlightOptions = {},
  dependencies: DependencyList = []
): HighlightStyle {
  const {
    direction = 'horizontal',
    cacheKey,
    animate = true,
    animateFromCachedPosition = true,
    measurement = 'border-box',
  } = options;
  const transition = animate ? HIGHLIGHT_TRANSITION : 'none';
  const cachedStyle = cacheKey ? cachedHighlightStyles.get(cacheKey) : undefined;
  const initialCachedStyleRef = useRef(cachedStyle);
  const hasMeasuredInitialPositionRef = useRef(false);
  const [style, setStyle] = useState<HighlightStyle>(
    cachedStyle ? { ...cachedStyle, transition: 'none' } : { transform: '', opacity: 0, transition: 'none' }
  );

  const measurePosition = useCallback((): MeasuredHighlightStyle | null => {
    const container = containerRef.current;
    if (!container || !activeItemId) {
      return null;
    }

    const activeButton = container.querySelector(
      `[data-highlight-id="${escapeHighlightId(activeItemId)}"]`
    ) as HTMLElement | null;

    if (!activeButton) {
      return null;
    }

    const containerRect = container.getBoundingClientRect();
    const buttonRect = activeButton.getBoundingClientRect();
    const computedStyle = measurement === 'content-box'
      ? window.getComputedStyle(activeButton)
      : null;
    const insetLeft = computedStyle
      ? cssPixels(computedStyle.borderLeftWidth) + cssPixels(computedStyle.paddingLeft)
      : 0;
    const insetRight = computedStyle
      ? cssPixels(computedStyle.paddingRight) + cssPixels(computedStyle.borderRightWidth)
      : 0;
    const insetTop = computedStyle
      ? cssPixels(computedStyle.borderTopWidth) + cssPixels(computedStyle.paddingTop)
      : 0;
    const insetBottom = computedStyle
      ? cssPixels(computedStyle.paddingBottom) + cssPixels(computedStyle.borderBottomWidth)
      : 0;
    const offsetX = buttonRect.left - containerRect.left + insetLeft;
    const offsetY = buttonRect.top - containerRect.top + insetTop;
    const measuredWidth = measurement === 'content-box'
      ? Math.max(0, buttonRect.width - insetLeft - insetRight)
      : activeButton.offsetWidth;
    const measuredHeight = measurement === 'content-box'
      ? Math.max(0, buttonRect.height - insetTop - insetBottom)
      : activeButton.offsetHeight;

    return {
      opacity: 1,
      transform: direction === 'horizontal'
        ? `translateX(${offsetX}px)`
        : `translate(${offsetX}px, ${offsetY}px)`,
      ...(direction === 'horizontal' && { width: `${measuredWidth}px` }),
      ...(direction === 'vertical' && {
        width: `${measuredWidth}px`,
        height: `${measuredHeight}px`,
      }),
    };
  }, [containerRef, activeItemId, direction, measurement]);

  const commitStyle = useCallback((nextStyle: MeasuredHighlightStyle, nextTransition = transition) => {
    setStyle({ ...nextStyle, transition: nextTransition });
    if (cacheKey) {
      cachedHighlightStyles.set(cacheKey, nextStyle);
    }
  }, [cacheKey, transition]);

  const recalculatePosition = useCallback((deferCachedInitialAnimation = false) => {
    const nextStyle = measurePosition();

    if (!nextStyle) {
      hasMeasuredInitialPositionRef.current = true;
      setStyle((current) => ({ ...current, opacity: 0, transition }));
      return () => {};
    }

    if (!hasMeasuredInitialPositionRef.current) {
      hasMeasuredInitialPositionRef.current = true;

      if (!initialCachedStyleRef.current || !animateFromCachedPosition) {
        commitStyle(nextStyle, 'none');
        return () => {};
      }

      if (deferCachedInitialAnimation) {
        return scheduleAfterNextPaint(() => {
          commitStyle(nextStyle);
        });
      }
    }

    commitStyle(nextStyle);
    return () => {};
  }, [animateFromCachedPosition, commitStyle, measurePosition, transition]);

  useLayoutEffect(() => {
    const cancelInitialUpdate = recalculatePosition(
      Boolean(initialCachedStyleRef.current && animateFromCachedPosition),
    );
    const container = containerRef.current;
    let resizeObserver: ResizeObserver | null = null;

    if (container) {
        resizeObserver = new ResizeObserver(() => {
            recalculatePosition();
        });
        resizeObserver.observe(container);
    }

    return () => {
        cancelInitialUpdate();
        if (resizeObserver) {
            resizeObserver.disconnect();
        }
    };
  }, [
    activeItemId,
    animateFromCachedPosition,
    recalculatePosition,
    containerRef.current?.children.length,
    ...dependencies,
  ]);

  return style;
}
