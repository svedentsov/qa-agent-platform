import { useState, useLayoutEffect, RefObject, useCallback, useRef } from 'react';

interface HighlightStyle {
  transform: string;
  width?: string;
  height?: string;
  opacity: number;
  transition?: string;
}

interface SlidingHighlightOptions {
  direction?: 'horizontal' | 'vertical';
}

export function useSlidingHighlight(
  containerRef: RefObject<HTMLElement>,
  activeItemId: string | null,
  options: SlidingHighlightOptions = {},
  dependencies: any[] = []
): HighlightStyle {
  const { direction = 'horizontal' } = options;
  // Используем ref вместо state для isInitialLoad, чтобы избежать ре-рендеров
  // и сохранить состояние между навигациями
  const isInitialLoadRef = useRef(true);
  const [style, setStyle] = useState<HighlightStyle>({ transform: '', opacity: 0 });

  const recalculatePosition = useCallback(() => {
    requestAnimationFrame(() => {
        const container = containerRef.current;
        if (!container || !activeItemId) {
          setStyle(s => ({ ...s, opacity: 0 }));
          return;
        }

        const activeButton = container.querySelector(`[data-highlight-id="${activeItemId}"]`) as HTMLElement;

        if (activeButton) {
          // Получаем computed стили контейнера для учёта padding
          const containerStyle = window.getComputedStyle(container);
          const paddingLeft = parseFloat(containerStyle.paddingLeft) || 0;
          const paddingTop = parseFloat(containerStyle.paddingTop) || 0;
          
          // Вычисляем позицию относительно контейнера с учётом padding
          const containerRect = container.getBoundingClientRect();
          const buttonRect = activeButton.getBoundingClientRect();
          
          const offsetX = buttonRect.left - containerRect.left;
          const offsetY = buttonRect.top - containerRect.top;
          
          const newStyle: Omit<HighlightStyle, 'transition'> = {
            opacity: 1,
            transform: direction === 'horizontal'
              ? `translateX(${offsetX}px)`
              : `translateY(${offsetY}px)`,
            ...(direction === 'horizontal' && { width: `${activeButton.offsetWidth}px` }),
            ...(direction === 'vertical' && { height: `${activeButton.offsetHeight}px` }),
          };

          if (isInitialLoadRef.current) {
            setStyle({ ...newStyle, transition: 'none' });
            setTimeout(() => { isInitialLoadRef.current = false; }, 50);
          } else {
            const transitionProperty = direction === 'horizontal' ? 'width' : 'height';
            setStyle({
              ...newStyle,
              transition: `transform 0.3s cubic-bezier(0.4, 0, 0.2, 1), ${transitionProperty} 0.3s cubic-bezier(0.4, 0, 0.2, 1)`,
            });
          }
        } else {
          setStyle(s => ({ ...s, opacity: 0 }));
        }
    });
  }, [containerRef, activeItemId, direction]);

  useLayoutEffect(() => {
    recalculatePosition();
    const container = containerRef.current;
    let resizeObserver: ResizeObserver | null = null;

    if (container) {
        resizeObserver = new ResizeObserver(() => {
            recalculatePosition();
        });
        resizeObserver.observe(container);
    }

    return () => {
        if (resizeObserver) {
            resizeObserver.disconnect();
        }
    };
  }, [activeItemId, recalculatePosition, containerRef.current?.children.length, ...dependencies]);

  return style;
}
