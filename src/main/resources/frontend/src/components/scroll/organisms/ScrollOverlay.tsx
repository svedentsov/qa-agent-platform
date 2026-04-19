import React, { useState, useRef, useCallback, useEffect, forwardRef, useImperativeHandle, HTMLAttributes } from 'react';
import { ScrollBar } from '../molecules/ScrollBar';
import styles from './ScrollOverlay.module.css';

interface ScrollOverlayProps extends HTMLAttributes<HTMLDivElement> {
  children: React.ReactNode;
  hidden?: boolean;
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

export const ScrollOverlay = forwardRef<HTMLDivElement, ScrollOverlayProps>(({ children, className = '', hidden = false, ...props }, forwardedRef) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const [scrollState, setScrollState] = useState<ScrollState>({
    scrollTop: 0,
    scrollLeft: 0,
    scrollHeight: 1,
    scrollWidth: 1,
    clientHeight: 0,
    clientWidth: 0
  });
  const [containerRect, setContainerRect] = useState<ContainerRect>({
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

  useImperativeHandle(forwardedRef, () => containerRef.current as HTMLDivElement, []);

  const getHorizontalScrollHost = useCallback((): HTMLElement | null => {
    if (!containerRef.current) return null;

    const parent = containerRef.current.parentElement as HTMLElement | null;
    if (parent && parent.scrollWidth > parent.clientWidth) {
      return parent;
    }

    return containerRef.current;
  }, []);

  // Автоскролл вправо при загрузке
  useEffect(() => {
    const timer = setTimeout(() => {
      if (containerRef.current) {
        containerRef.current.scrollLeft = containerRef.current.scrollWidth;
      }
    }, 0);
    return () => clearTimeout(timer);
  }, []);

  const updateScrollState = useCallback(() => {
    if (containerRef.current) {
      const { scrollTop, scrollHeight, clientHeight } = containerRef.current;
      const horizontalHost = getHorizontalScrollHost();
      const scrollLeft = horizontalHost?.scrollLeft ?? 0;
      const scrollWidth = horizontalHost?.scrollWidth ?? 1;
      const clientWidth = horizontalHost?.clientWidth ?? 0;
      const rect = containerRef.current.getBoundingClientRect();
      const parentRect = containerRef.current.parentElement?.getBoundingClientRect();
      const hostRect = horizontalHost?.getBoundingClientRect();
      const visibleTop = parentRect ? Math.max(rect.top, parentRect.top) : rect.top;
      const visibleLeft = parentRect ? Math.max(rect.left, parentRect.left) : rect.left;
      const visibleRight = parentRect ? Math.min(rect.right, parentRect.right) : rect.right;
      const visibleBottom = parentRect ? Math.min(rect.bottom, parentRect.bottom) : rect.bottom;
      const hostVisibleTop = parentRect && hostRect ? Math.max(hostRect.top, parentRect.top) : (hostRect?.top ?? visibleTop);
      const hostVisibleLeft = parentRect && hostRect ? Math.max(hostRect.left, parentRect.left) : (hostRect?.left ?? visibleLeft);
      const hostVisibleRight = parentRect && hostRect ? Math.min(hostRect.right, parentRect.right) : (hostRect?.right ?? visibleRight);
      const hostVisibleBottom = parentRect && hostRect ? Math.min(hostRect.bottom, parentRect.bottom) : (hostRect?.bottom ?? visibleBottom);

      setScrollState({ scrollTop, scrollLeft, scrollHeight, scrollWidth, clientHeight, clientWidth });
      setContainerRect({
        top: visibleTop,
        left: visibleLeft,
        right: visibleRight,
        bottom: visibleBottom,
        width: Math.max(0, visibleRight - visibleLeft),
        height: Math.max(0, visibleBottom - visibleTop)
      });
      setHorizontalHostRect({
        top: hostVisibleTop,
        left: hostVisibleLeft,
        right: hostVisibleRight,
        bottom: hostVisibleBottom,
        width: Math.max(0, hostVisibleRight - hostVisibleLeft),
        height: Math.max(0, hostVisibleBottom - hostVisibleTop)
      });
    }
  }, [getHorizontalScrollHost]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    const horizontalHost = getHorizontalScrollHost();

    const rafId = requestAnimationFrame(() => {
      updateScrollState();
    });

    const handleScroll = () => updateScrollState();
    const handleResize = () => updateScrollState();

    container.addEventListener('scroll', handleScroll, { passive: true });
    if (horizontalHost && horizontalHost !== container) {
      horizontalHost.addEventListener('scroll', handleScroll, { passive: true });
    }
    window.addEventListener('resize', handleResize);

    return () => {
      cancelAnimationFrame(rafId);
      container.removeEventListener('scroll', handleScroll);
      if (horizontalHost && horizontalHost !== container) {
        horizontalHost.removeEventListener('scroll', handleScroll);
      }
      window.removeEventListener('resize', handleResize);
    };
  }, [updateScrollState, getHorizontalScrollHost]);

  const handleScroll = useCallback((scrollTop: number) => {
    if (containerRef.current) {
      containerRef.current.scrollTop = scrollTop;
      updateScrollState();
    }
  }, [updateScrollState]);

  const handleHorizontalScroll = useCallback((scrollLeft: number) => {
    const horizontalHost = getHorizontalScrollHost();
    if (horizontalHost) {
      horizontalHost.scrollLeft = scrollLeft;
      updateScrollState();
    }
  }, [getHorizontalScrollHost, updateScrollState]);

  const hasScroll = scrollState.scrollHeight > scrollState.clientHeight;
  const hasHorizontalScroll = scrollState.scrollWidth > scrollState.clientWidth;

  return (
    <div
      ref={containerRef}
      className={`${styles.container} ${className}`}
      onMouseEnter={() => setIsHovered(true)}
      onMouseLeave={() => setIsHovered(false)}
      {...props}
    >
      {children}

      {hasScroll && (
        <div
          className={`${styles.overlay} ${styles.overlayVertical} ${isHovered ? styles.overlayVisible : styles.overlayIdle}`}
          style={{
            top: containerRect.top,
            left: containerRect.right - 14,
            height: containerRect.height,
          }}
        >
          <ScrollBar
            scrollTop={scrollState.scrollTop}
            scrollHeight={scrollState.scrollHeight}
            containerHeight={containerRect.height}
            onScroll={handleScroll}
          />
        </div>
      )}

      {hasHorizontalScroll && (
        <div
          className={`${styles.overlay} ${styles.overlayHorizontal} ${isHovered ? styles.overlayVisible : styles.overlayIdle}`}
          style={{
            top: horizontalHostRect.bottom - 14,
            left: horizontalHostRect.left,
            width: horizontalHostRect.width,
          }}
        >
          <ScrollBar
            orientation="horizontal"
            scrollTop={scrollState.scrollLeft}
            scrollHeight={scrollState.scrollWidth}
            containerHeight={scrollState.clientWidth}
            onScroll={handleHorizontalScroll}
          />
        </div>
      )}
    </div>
  );
});
