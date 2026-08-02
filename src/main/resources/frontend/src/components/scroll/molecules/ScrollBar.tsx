import React, { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { ScrollThumb } from '../atoms/ScrollThumb';
import styles from './ScrollBar.module.css';
import tooltipStyles from '../../shared/tooltip.module.css';

const MARKER_HIT_SIZE = 28;

export interface ScrollMarker {
  id: string;
  label: string;
  scrollTop: number;
  active?: boolean;
}

interface ScrollBarProps {
  scrollTop: number;
  scrollHeight: number;
  containerHeight: number;
  trackSize?: number;
  orientation?: 'vertical' | 'horizontal';
  markers?: ScrollMarker[];
  onScroll: (scrollTop: number) => void;
  onDragChange?: (isDragging: boolean) => void;
  onMarkerClick?: (marker: ScrollMarker) => void;
}

export const ScrollBar: React.FC<ScrollBarProps> = ({
  scrollTop,
  scrollHeight,
  containerHeight,
  trackSize = containerHeight,
  orientation = 'vertical',
  markers = [],
  onScroll,
  onDragChange,
  onMarkerClick
}) => {
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipTriggerRef = useRef<HTMLButtonElement | null>(null);
  const hideTooltipTimeoutRef = useRef<number | null>(null);
  const showTooltipFrameRef = useRef<number | null>(null);
  const tooltipRoot = typeof document !== 'undefined' ? document.getElementById('tooltip-root') : null;
  const [tooltipMarker, setTooltipMarker] = useState<ScrollMarker | null>(null);
  const [tooltipVisible, setTooltipVisible] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const maxScroll = scrollHeight - containerHeight;

  const updateMarkerTooltipPosition = useCallback((trigger: HTMLButtonElement) => {
    const triggerRect = trigger.getBoundingClientRect();
    const tooltipRect = tooltipRef.current?.getBoundingClientRect();
    const tooltipWidth = tooltipRect?.width ?? 220;
    const tooltipHeight = tooltipRect?.height ?? 24;
    const space = 8;
    let top = triggerRect.top + (triggerRect.height / 2) - (tooltipHeight / 2);
    let left = triggerRect.left - tooltipWidth - space;

    if (left < space) {
      left = triggerRect.right + space;
    }
    if (left + tooltipWidth > window.innerWidth - space) {
      left = window.innerWidth - tooltipWidth - space;
    }
    if (top < space) {
      top = space;
    }
    if (top + tooltipHeight > window.innerHeight - space) {
      top = window.innerHeight - tooltipHeight - space;
    }

    setTooltipPos({ top, left });
  }, []);

  const showMarkerTooltip = useCallback((trigger: HTMLButtonElement, marker: ScrollMarker) => {
    if (hideTooltipTimeoutRef.current !== null) {
      window.clearTimeout(hideTooltipTimeoutRef.current);
      hideTooltipTimeoutRef.current = null;
    }
    if (showTooltipFrameRef.current !== null) {
      window.cancelAnimationFrame(showTooltipFrameRef.current);
      showTooltipFrameRef.current = null;
    }

    tooltipTriggerRef.current = trigger;
    setTooltipMarker(marker);
    setTooltipVisible(false);
    updateMarkerTooltipPosition(trigger);

    showTooltipFrameRef.current = window.requestAnimationFrame(() => {
      showTooltipFrameRef.current = window.requestAnimationFrame(() => {
        updateMarkerTooltipPosition(trigger);
        setTooltipVisible(true);
        showTooltipFrameRef.current = null;
      });
    });
  }, [updateMarkerTooltipPosition]);

  const hideMarkerTooltip = useCallback(() => {
    if (showTooltipFrameRef.current !== null) {
      window.cancelAnimationFrame(showTooltipFrameRef.current);
      showTooltipFrameRef.current = null;
    }

    setTooltipVisible(false);
    tooltipTriggerRef.current = null;

    if (hideTooltipTimeoutRef.current !== null) {
      window.clearTimeout(hideTooltipTimeoutRef.current);
    }

    hideTooltipTimeoutRef.current = window.setTimeout(() => {
      setTooltipMarker(null);
      hideTooltipTimeoutRef.current = null;
    }, 150);
  }, []);

  const hideMarkerTooltipOnExit = useCallback(() => {
    hideMarkerTooltip();
  }, [hideMarkerTooltip]);

  useLayoutEffect(() => {
    if (!tooltipMarker || !tooltipTriggerRef.current) {
      return;
    }

    updateMarkerTooltipPosition(tooltipTriggerRef.current);
  }, [tooltipMarker, tooltipVisible, updateMarkerTooltipPosition]);

  useEffect(() => () => {
    if (hideTooltipTimeoutRef.current !== null) {
      window.clearTimeout(hideTooltipTimeoutRef.current);
    }
    if (showTooltipFrameRef.current !== null) {
      window.cancelAnimationFrame(showTooltipFrameRef.current);
    }
  }, []);

  useEffect(() => {
    if (!tooltipVisible || !tooltipTriggerRef.current) {
      return undefined;
    }

    const handlePointerMove = (event: PointerEvent | MouseEvent) => {
      const trigger = tooltipTriggerRef.current;

      if (!trigger) {
        return;
      }

      const rect = trigger.getBoundingClientRect();
      const isInsideTrigger = event.clientX >= rect.left
        && event.clientX <= rect.right
        && event.clientY >= rect.top
        && event.clientY <= rect.bottom;

      if (!isInsideTrigger) {
        hideMarkerTooltip();
      }
    };

    document.addEventListener('pointermove', handlePointerMove, { passive: true });
    document.addEventListener('mousemove', handlePointerMove, { passive: true });

    return () => {
      document.removeEventListener('pointermove', handlePointerMove);
      document.removeEventListener('mousemove', handlePointerMove);
    };
  }, [hideMarkerTooltip, tooltipVisible]);
  
  if (maxScroll <= 0) {
    return null;
  }

  const scrollRatio = scrollTop / maxScroll;
  const thumbSize = Math.max(20, (containerHeight / scrollHeight) * trackSize);
  const thumbTravel = Math.max(1, trackSize - thumbSize);
  const thumbPosition = scrollRatio * thumbTravel;

  const handleTrackClick = (e: React.MouseEvent) => {
    e.stopPropagation();
    e.preventDefault();
    const rect = e.currentTarget.getBoundingClientRect();
    const clickOffset = orientation === 'horizontal'
      ? e.clientX - rect.left
      : e.clientY - rect.top;
    const measuredTrackSize = orientation === 'horizontal' ? rect.width : rect.height;
    const measuredThumbSize = Math.max(20, (containerHeight / scrollHeight) * measuredTrackSize);
    const measuredThumbTravel = Math.max(1, measuredTrackSize - measuredThumbSize);
    const newScrollTop = ((clickOffset - measuredThumbSize / 2) / measuredThumbTravel) * maxScroll;
    onScroll(Math.max(0, Math.min(newScrollTop, maxScroll)));
  };

  const handleThumbMouseDown = (e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    const startPointer = orientation === 'horizontal' ? e.clientX : e.clientY;
    const startScrollTop = scrollTop;
    const previousUserSelect = document.body.style.userSelect;
    const previousWebkitUserSelect = (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect;
    document.body.style.userSelect = 'none';
    (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect = 'none';
    window.getSelection()?.removeAllRanges();
    onDragChange?.(true);

    const handleMouseMove = (moveEvent: MouseEvent) => {
      moveEvent.preventDefault();
      const currentPointer = orientation === 'horizontal' ? moveEvent.clientX : moveEvent.clientY;
      const deltaPointer = currentPointer - startPointer;
      const deltaScroll = (deltaPointer / thumbTravel) * maxScroll;
      onScroll(Math.max(0, Math.min(startScrollTop + deltaScroll, maxScroll)));
    };

    const handleMouseUp = () => {
      document.body.style.userSelect = previousUserSelect;
      (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect = previousWebkitUserSelect;
      onDragChange?.(false);
      document.removeEventListener('mousemove', handleMouseMove);
      document.removeEventListener('mouseup', handleMouseUp);
    };

    document.addEventListener('mousemove', handleMouseMove);
    document.addEventListener('mouseup', handleMouseUp);
  };

  const markerTravel = Math.max(1, trackSize - MARKER_HIT_SIZE);
  const getMarkerPosition = (marker: ScrollMarker) => {
    const ratio = Math.max(0, Math.min(marker.scrollTop / maxScroll, 1));
    return MARKER_HIT_SIZE / 2 + ratio * markerTravel;
  };

  const handleMarkerClick = (event: React.MouseEvent<HTMLButtonElement>, marker: ScrollMarker) => {
    event.preventDefault();
    event.stopPropagation();
    showMarkerTooltip(event.currentTarget, marker);

    if (onMarkerClick) {
      onMarkerClick(marker);
      return;
    }

    onScroll(Math.max(0, Math.min(marker.scrollTop, maxScroll)));
  };

  return (
    <div
      className={`${styles.scrollBar} ${orientation === 'horizontal' ? styles.scrollBarHorizontal : styles.scrollBarVertical}`}
      data-orientation={orientation}
      data-scrollbar-track="true"
      onClick={handleTrackClick}
      style={orientation === 'horizontal' ? { width: trackSize } : { height: trackSize }}
    >
      {markers.map(marker => {
        const markerPosition = getMarkerPosition(marker);
        const markerStyle = orientation === 'horizontal'
          ? { left: markerPosition }
          : { top: markerPosition };

        return (
          <button
            key={marker.id}
            type="button"
            className={`${styles.marker} ${orientation === 'horizontal' ? styles.markerHorizontal : styles.markerVertical} ${marker.active ? styles.markerActive : ''}`}
            style={markerStyle}
            aria-label={marker.label}
            aria-current={marker.active ? 'true' : undefined}
            onFocus={event => showMarkerTooltip(event.currentTarget, marker)}
            onBlur={hideMarkerTooltip}
            onPointerEnter={event => showMarkerTooltip(event.currentTarget, marker)}
            onPointerMove={event => updateMarkerTooltipPosition(event.currentTarget)}
            onPointerLeave={hideMarkerTooltipOnExit}
            onPointerDown={event => showMarkerTooltip(event.currentTarget, marker)}
            onMouseDown={event => {
              event.stopPropagation();
              showMarkerTooltip(event.currentTarget, marker);
            }}
            onClick={event => handleMarkerClick(event, marker)}
          />
        );
      })}
      <ScrollThumb
        position={thumbPosition}
        size={thumbSize}
        orientation={orientation}
        onMouseDown={handleThumbMouseDown}
      />
      {tooltipRoot && tooltipMarker && createPortal(
        <div
          ref={tooltipRef}
          className={`${tooltipStyles.tooltipPortal} ${tooltipVisible ? tooltipStyles.visible : ''}`}
          style={{ top: tooltipPos.top, left: tooltipPos.left }}
          role="tooltip"
        >
          <div className={tooltipStyles.tooltipBody}>
            <span className={tooltipStyles.tooltipTitle}>{tooltipMarker.label}</span>
          </div>
        </div>,
        tooltipRoot
      )}
    </div>
  );
};
