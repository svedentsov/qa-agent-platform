import React, {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { cspClassName } from '../../security/cspDynamicStyles';
import styles from './PushQualityResizableRailLayout.module.css';

const DEFAULT_RAIL_WIDTH = 304;
const DEFAULT_MINIMUM_RAIL_WIDTH = 260;
const DEFAULT_MINIMUM_MAIN_WIDTH = 520;
const DEFAULT_MAXIMUM_RAIL_WIDTH = 520;
const RESIZE_HANDLE_WIDTH = 10;
const KEYBOARD_STEP = 24;

const clampRailWidth = (
  width: number,
  minimumWidth: number,
  maximumWidth: number,
): number => Math.min(
  Math.max(minimumWidth, maximumWidth),
  Math.max(minimumWidth, Math.round(width)),
);

const storedRailWidth = (
  storageKey: string,
  fallback: number,
  minimumWidth: number,
): number => {
  if (typeof window === 'undefined') return fallback;
  try {
    const stored = Number.parseInt(window.localStorage.getItem(storageKey) ?? '', 10);
    return Number.isFinite(stored) && stored >= minimumWidth ? stored : fallback;
  } catch {
    return fallback;
  }
};

export interface PushQualityResizableRailLayoutProps {
  main: ReactNode;
  rail: ReactNode;
  railAriaLabel: string;
  resizeAriaLabel: string;
  storageKey: string;
  className?: string;
  mainClassName?: string;
  railClassName?: string;
  defaultRailWidth?: number;
  minimumRailWidth?: number;
  minimumMainWidth?: number;
  maximumRailWidth?: number;
}

/**
 * Shared central-content/right-rail composition used by Push Quality detail
 * workspaces. The visible divider stays one pixel wide while preserving a
 * ten-pixel pointer target and complete keyboard control.
 */
export const PushQualityResizableRailLayout = ({
  main,
  rail,
  railAriaLabel,
  resizeAriaLabel,
  storageKey,
  className = '',
  mainClassName = '',
  railClassName = '',
  defaultRailWidth = DEFAULT_RAIL_WIDTH,
  minimumRailWidth = DEFAULT_MINIMUM_RAIL_WIDTH,
  minimumMainWidth = DEFAULT_MINIMUM_MAIN_WIDTH,
  maximumRailWidth = DEFAULT_MAXIMUM_RAIL_WIDTH,
}: PushQualityResizableRailLayoutProps) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const resizeSessionRef = useRef<{
    pointerId: number;
    startX: number;
    startWidth: number;
    maximumWidth: number;
  } | null>(null);
  const [railWidth, setRailWidth] = useState(() => storedRailWidth(
    storageKey,
    defaultRailWidth,
    minimumRailWidth,
  ));
  const [availableMaximumWidth, setAvailableMaximumWidth] = useState(
    maximumRailWidth,
  );
  const [resizing, setResizing] = useState(false);

  const displayedRailWidth = clampRailWidth(
    railWidth,
    minimumRailWidth,
    availableMaximumWidth,
  );

  const measureMaximumWidth = useCallback(() => {
    const container = containerRef.current;
    if (!container) return maximumRailWidth;
    const bounds = container.getBoundingClientRect();
    if (bounds.width <= 0) return maximumRailWidth;
    return Math.max(
      minimumRailWidth,
      Math.min(
        maximumRailWidth,
        Math.floor(bounds.width - minimumMainWidth - RESIZE_HANDLE_WIDTH - 8),
      ),
    );
  }, [maximumRailWidth, minimumMainWidth, minimumRailWidth]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return undefined;
    const updateBounds = () => setAvailableMaximumWidth(measureMaximumWidth());
    updateBounds();
    const observer = typeof ResizeObserver === 'function'
      ? new ResizeObserver(updateBounds)
      : null;
    observer?.observe(container);
    window.addEventListener('resize', updateBounds);
    return () => {
      observer?.disconnect();
      window.removeEventListener('resize', updateBounds);
    };
  }, [measureMaximumWidth]);

  useEffect(() => {
    try {
      window.localStorage.setItem(storageKey, String(railWidth));
    } catch {
      // A blocked preference store must not affect the editor itself.
    }
  }, [railWidth, storageKey]);

  useEffect(() => {
    const finishResize = (event: PointerEvent, cancelled: boolean) => {
      const session = resizeSessionRef.current;
      if (!session || session.pointerId !== event.pointerId) return;
      resizeSessionRef.current = null;
      if (cancelled) setRailWidth(session.startWidth);
      setResizing(false);
    };
    const handlePointerMove = (event: PointerEvent) => {
      const session = resizeSessionRef.current;
      if (!session || session.pointerId !== event.pointerId) return;
      if (event.buttons === 0) {
        finishResize(event, false);
        return;
      }
      event.preventDefault();
      setRailWidth(clampRailWidth(
        session.startWidth + session.startX - event.clientX,
        minimumRailWidth,
        session.maximumWidth,
      ));
    };
    const handlePointerUp = (event: PointerEvent) => finishResize(event, false);
    const handlePointerCancel = (event: PointerEvent) => finishResize(event, true);
    window.addEventListener('pointermove', handlePointerMove, { passive: false });
    window.addEventListener('pointerup', handlePointerUp);
    window.addEventListener('pointercancel', handlePointerCancel);
    return () => {
      window.removeEventListener('pointermove', handlePointerMove);
      window.removeEventListener('pointerup', handlePointerUp);
      window.removeEventListener('pointercancel', handlePointerCancel);
    };
  }, [minimumRailWidth]);

  const startResize = useCallback((event: React.PointerEvent<HTMLDivElement>) => {
    if (event.button !== 0 && event.button !== undefined) return;
    event.preventDefault();
    const nextMaximumWidth = measureMaximumWidth();
    const startWidth = clampRailWidth(
      displayedRailWidth,
      minimumRailWidth,
      nextMaximumWidth,
    );
    resizeSessionRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startWidth,
      maximumWidth: nextMaximumWidth,
    };
    setAvailableMaximumWidth(nextMaximumWidth);
    setRailWidth(startWidth);
    setResizing(true);
    try {
      event.currentTarget.setPointerCapture?.(event.pointerId);
    } catch {
      // Window listeners keep resizing available in embedded browsers.
    }
  }, [displayedRailWidth, measureMaximumWidth, minimumRailWidth]);

  const resizeWithKeyboard = useCallback((event: React.KeyboardEvent<HTMLDivElement>) => {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    const nextMaximumWidth = measureMaximumWidth();
    setAvailableMaximumWidth(nextMaximumWidth);
    setRailWidth(current => {
      const displayedCurrent = clampRailWidth(
        current,
        minimumRailWidth,
        nextMaximumWidth,
      );
      if (event.key === 'Home') return minimumRailWidth;
      if (event.key === 'End') return nextMaximumWidth;
      return clampRailWidth(
        displayedCurrent + (event.key === 'ArrowLeft' ? KEYBOARD_STEP : -KEYBOARD_STEP),
        minimumRailWidth,
        nextMaximumWidth,
      );
    });
  }, [measureMaximumWidth, minimumRailWidth]);

  const resetWidth = useCallback(() => {
    const nextMaximumWidth = measureMaximumWidth();
    setAvailableMaximumWidth(nextMaximumWidth);
    setRailWidth(clampRailWidth(
      defaultRailWidth,
      minimumRailWidth,
      nextMaximumWidth,
    ));
  }, [defaultRailWidth, measureMaximumWidth, minimumRailWidth]);

  const layoutStyle = {
    '--push-quality-resizable-rail-width': `${displayedRailWidth}px`,
    '--push-quality-resizable-rail-min-width': `${minimumRailWidth}px`,
    '--push-quality-resizable-main-min-width': `${minimumMainWidth}px`,
  };

  return (
    <div ref={containerRef} className={`${styles.container} ${className}`}>
      <div
        className={cspClassName(layoutStyle, styles.layout)}
        data-push-quality-resizable-rail="true"
        data-resizing={resizing || undefined}
      >
        <div className={`${styles.main} ${mainClassName}`}>{main}</div>
        <div
          className={styles.resizeHandle}
          role="separator"
          aria-label={resizeAriaLabel}
          aria-orientation="vertical"
          aria-valuemin={minimumRailWidth}
          aria-valuemax={availableMaximumWidth}
          aria-valuenow={displayedRailWidth}
          aria-valuetext={`${displayedRailWidth} пикселей`}
          tabIndex={0}
          title="Перетащите для изменения ширины. Стрелки — изменить, Home — минимум, End — максимум, двойной клик — сбросить"
          onPointerDown={startResize}
          onKeyDown={resizeWithKeyboard}
          onDoubleClick={resetWidth}
        />
        <aside
          className={`${styles.rail} ${railClassName}`}
          aria-label={railAriaLabel}
        >
          {rail}
        </aside>
      </div>
    </div>
  );
};
